package com.maxobdpro.app.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.random.Random

interface ObdTransport {
    val isConnected: Boolean
    val connectionName: String
    suspend fun connect(): Result<Unit>
    suspend fun sendCommand(command: String, timeoutMs: Long = 2800L): String
    suspend fun disconnect()
}

/**
 * Standard Bluetooth Classic SPP (RFCOMM) transport for ELM327 / MaxOBD / Konnwei adapters.
 */
@SuppressLint("MissingPermission")
class BluetoothClassicTransport(
    private val adapter: BluetoothAdapter,
    private val address: String,
    private val deviceName: String
) : ObdTransport {

    private val sppUuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    private val mutex = Mutex()

    override val isConnected: Boolean
        get() = socket?.isConnected == true

    override val connectionName: String
        get() = "$deviceName (BT Classic)"

    override suspend fun connect(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            adapter.cancelDiscovery()
            val device: BluetoothDevice = adapter.getRemoteDevice(address)
            val rfcomm = try {
                device.createRfcommSocketToServiceRecord(sppUuid).also { it.connect() }
            } catch (_: Exception) {
                try {
                    device.createInsecureRfcommSocketToServiceRecord(sppUuid).also { it.connect() }
                } catch (_: Exception) {
                    @Suppress("UNCHECKED_CAST")
                    val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    (m.invoke(device, 1) as BluetoothSocket).also { it.connect() }
                }
            }
            socket = rfcomm
            input = rfcomm.inputStream
            output = rfcomm.outputStream
        }
    }

    override suspend fun sendCommand(command: String, timeoutMs: Long): String = mutex.withLock {
        withContext(Dispatchers.IO) {
            val out = output ?: return@withContext "ERROR: NOT CONNECTED"
            val inp = input ?: return@withContext "ERROR: NOT CONNECTED"

            while (inp.available() > 0) {
                inp.read()
            }

            val payload = (command.trim() + "\r").toByteArray(Charsets.US_ASCII)
            out.write(payload)
            out.flush()

            val sb = StringBuilder()
            val start = System.currentTimeMillis()
            val buffer = ByteArray(256)

            while (System.currentTimeMillis() - start < timeoutMs) {
                if (inp.available() > 0) {
                    val read = inp.read(buffer)
                    if (read > 0) {
                        val chunk = String(buffer, 0, read, Charsets.US_ASCII)
                        sb.append(chunk)
                        if (sb.contains('>')) {
                            break
                        }
                    }
                } else {
                    delay(15)
                }
            }
            sb.toString()
                .replace(">", "")
                .replace("\r", "\n")
                .trim()
        }
    }

    override suspend fun disconnect() = withContext(Dispatchers.IO) {
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
    }
}

/**
 * Bluetooth Low Energy (BLE GATT) transport for Konnwei / MaxOBD BLE 5.x adapters.
 */
@SuppressLint("MissingPermission")
class BleObdTransport(
    private val context: Context,
    private val adapter: BluetoothAdapter,
    private val address: String,
    private val deviceName: String
) : ObdTransport {

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private val mutex = Mutex()
    private val responseBuffer = StringBuilder()
    private var responseSignal: CompletableDeferred<String>? = null
    private var connectedFlag = false

    private val preferredServicePrefixes = listOf("0000fff0", "0000ffe0", "6e400001")
    private val cccdUuid = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    override val isConnected: Boolean
        get() = connectedFlag && writeChar != null

    override val connectionName: String
        get() = "$deviceName (BLE)"

    override suspend fun connect(): Result<Unit> = withContext(Dispatchers.IO) {
        val ready = CompletableDeferred<Result<Unit>>()
        val device = adapter.getRemoteDevice(address)

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                try {
                    if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                        connectedFlag = true
                        g.discoverServices()
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        connectedFlag = false
                        if (!ready.isCompleted) {
                            ready.complete(Result.failure(IllegalStateException("BLE desconectado (status=$status)")))
                        }
                    }
                } catch (t: Throwable) {
                    if (!ready.isCompleted) ready.complete(Result.failure(t))
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                try {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        if (!ready.isCompleted) {
                            ready.complete(Result.failure(IllegalStateException("Error descubriendo servicios BLE (status=$status)")))
                        }
                        return
                    }

                    val services = g.services.sortedBy { svc ->
                        val uuidStr = svc.uuid.toString().lowercase()
                        val idx = preferredServicePrefixes.indexOfFirst { uuidStr.startsWith(it) }
                        if (idx >= 0) idx else 99
                    }

                    for (svc in services) {
                        val w = svc.characteristics.firstOrNull {
                            (it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0
                        }
                        val n = svc.characteristics.firstOrNull {
                            (it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                                BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
                        }
                        if (w != null && n != null) {
                            writeChar = w
                            notifyChar = n
                            g.setCharacteristicNotification(n, true)
                            val desc = n.getDescriptor(cccdUuid)
                            if (desc != null) {
                                val started = runCatching {
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                        g.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == android.bluetooth.BluetoothStatusCodes.SUCCESS
                                    } else {
                                        @Suppress("DEPRECATION")
                                        desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                                        @Suppress("DEPRECATION")
                                        g.writeDescriptor(desc)
                                    }
                                }.getOrDefault(false)
                                if (started) return
                            }
                            if (!ready.isCompleted) ready.complete(Result.success(Unit))
                            return
                        }
                    }
                    if (!ready.isCompleted) {
                        ready.complete(Result.failure(IllegalStateException("No se encontró servicio UART BLE compatible")))
                    }
                } catch (t: Throwable) {
                    if (!ready.isCompleted) ready.complete(Result.failure(t))
                }
            }

            override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (!ready.isCompleted) {
                    ready.complete(Result.success(Unit))
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                runCatching {
                    @Suppress("DEPRECATION")
                    val bytes = characteristic.value ?: return
                    handleIncomingBytes(bytes)
                }
            }

            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                runCatching { handleIncomingBytes(value) }
            }
        }

        return@withContext runCatching {
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            withTimeoutOrNull(10_000L) { ready.await() }
                ?: Result.failure(IllegalStateException("Tiempo agotado conectando BLE"))
        }.getOrElse { Result.failure(it) }
    }

    private fun handleIncomingBytes(bytes: ByteArray) {
        val text = String(bytes, Charsets.US_ASCII)
        synchronized(responseBuffer) {
            responseBuffer.append(text)
            if (responseBuffer.contains('>')) {
                val full = responseBuffer.toString()
                    .replace(">", "")
                    .replace("\r", "\n")
                    .trim()
                responseBuffer.clear()
                responseSignal?.complete(full)
            }
        }
    }

    override suspend fun sendCommand(command: String, timeoutMs: Long): String = mutex.withLock {
        val g = gatt ?: return@withLock "ERROR: NOT CONNECTED"
        val w = writeChar ?: return@withLock "ERROR: NO WRITE CHAR"

        synchronized(responseBuffer) {
            responseBuffer.clear()
        }
        val signal = CompletableDeferred<String>()
        responseSignal = signal

        val payload = (command.trim() + "\r").toByteArray(Charsets.US_ASCII)
        val writeType = if ((w.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        val wrote = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(w, payload, writeType) == android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                w.value = payload
                w.writeType = writeType
                @Suppress("DEPRECATION")
                g.writeCharacteristic(w)
            }
        }.getOrDefault(false)
        if (!wrote) {
            responseSignal = null
            return@withLock "ERROR: WRITE FAILED"
        }

        val result = withTimeoutOrNull(timeoutMs) { signal.await() }
        responseSignal = null
        result ?: synchronized(responseBuffer) {
            val partial = responseBuffer.toString().trim()
            responseBuffer.clear()
            partial.ifEmpty { "NO DATA" }
        }
    }

    override suspend fun disconnect() {
        connectedFlag = false
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        writeChar = null
        notifyChar = null
    }
}

/**
 * Realistic simulator for a 2026 Chevrolet Colorado Z71 4x4 (2.7L TurboMax)
 * so the user can test every workflow without being inside the truck.
 */
class SimulatorObdTransport : ObdTransport {
    private var connected = false
    private var currentHeader = "7DF"
    private var dtcsCleared = false
    private var tick = 0

    override val isConnected: Boolean
        get() = connected

    override val connectionName: String
        get() = "Simulador Colorado Z71 2016 (LFX)"

    override suspend fun connect(): Result<Unit> {
        delay(350)
        connected = true
        return Result.success(Unit)
    }

    override suspend fun sendCommand(command: String, timeoutMs: Long): String {
        delay(55)
        val cmd = command.trim().uppercase()

        if (cmd.startsWith("ATSH")) {
            currentHeader = cmd.removePrefix("ATSH").trim()
            return "OK"
        }
        if (cmd.startsWith("ATCRA") || cmd == "ATCAF1" || cmd == "ATE0" || cmd == "ATL0" ||
            cmd == "ATS0" || cmd == "ATH1" || cmd == "ATH0" || cmd == "ATSP0" || cmd == "ATAR"
        ) {
            return "OK"
        }

        return when (cmd) {
            "ATZ" -> "ELM327 v2.3 (MaxOBD Sim)"
            "ATRV" -> "14.2V"
            "ATDP" -> "AUTO, ISO 15765-4 (CAN 11/500)"
            "0902", "09 02" ->
                // 1GCGTDE31G1366280 in ASCII hex
                "7E8 10 14 49 02 01 31 47 43\n7E8 21 47 54 44 45 33 31 47\n7E8 22 31 33 36 36 32 38 30"
            "0100" -> "7E8 06 41 00 BE 3F A8 13"
            "0101" -> if (dtcsCleared) "7E8 06 41 01 00 07 65 00" else "7E8 06 41 01 82 07 65 00"
            "03" -> if (dtcsCleared) "7E8 02 43 00" else "7E8 06 43 02 01 71 01 74"
            "07" -> if (dtcsCleared) "7E8 02 47 00" else "7E8 04 47 01 00 16"
            "0A" -> "7E8 02 4A 00"
            "04" -> {
                dtcsCleared = true
                "7E8 01 44"
            }
            "020C00" -> "7E8 04 42 0C 1F 40" // 2000 RPM
            "020D00" -> "7E8 03 42 0D 44"    // 68 km/h
            "020500" -> "7E8 03 42 05 84"    // 92 C
            "020400" -> "7E8 03 42 04 A6"    // 65%
            "020600" -> "7E8 03 42 06 90"    // +12.5%
            "020700" -> "7E8 03 42 07 8C"    // +9.4%
            "020B00" -> "7E8 03 42 0B 9B"    // 155 kPa
            "010C" -> {
                tick++
                val rpm = 780 + (tick % 6) * 280 + Random.nextInt(0, 60)
                val raw = rpm * 4
                "7E8 04 41 0C %02X %02X".format((raw shr 8) and 0xFF, raw and 0xFF)
            }
            "010D" -> {
                val spd = ((tick % 8) * 11).coerceIn(0, 120)
                "7E8 03 41 0D %02X".format(spd)
            }
            "0105" -> {
                val temp = 88 + (tick % 5)
                "7E8 03 41 05 %02X".format(temp + 40)
            }
            "010B" -> {
                val kpa = 34 + (tick % 7) * 9
                "7E8 03 41 0B %02X".format(kpa)
            }
            "010E" -> {
                val adv = (14 + (tick % 6) * 3)
                "7E8 03 41 0E %02X".format((adv + 64) * 2)
            }
            "0123" -> {
                val rail = 450 + (tick % 5) * 40 // ~4500-6100 kPa SIDI
                "7E8 04 41 23 %02X %02X".format((rail shr 8) and 0xFF, rail and 0xFF)
            }
            "0104" -> {
                val load = ((24 + (tick % 6) * 9) * 255.0 / 100.0).roundToInt()
                "7E8 03 41 04 %02X".format(load)
            }
            "0111" -> {
                val thr = ((14 + (tick % 5) * 10) * 255.0 / 100.0).roundToInt()
                "7E8 03 41 11 %02X".format(thr)
            }
            "0106" -> "7E8 03 41 06 84"
            "0107" -> "7E8 03 41 07 88"
            "010F" -> "7E8 03 41 0F 44"
            "0142" -> "7E8 04 41 42 37 14" // ~14.10V
            "1902AF", "19 02 AF" -> handleSimulatedUds()
            else -> "NO DATA"
        }
    }

    private fun handleSimulatedUds(): String {
        return when (currentHeader) {
            "7E0" -> if (dtcsCleared) "7E8 03 59 02 FF" else "7E8 07 59 02 FF 01 71 00 2F"
            "7E1" -> "7E9 03 59 02 FF" // TCM 6L50 OK
            "7E4" -> "7EC 03 59 02 FF" // TCCM 4x4 OK
            "243" -> if (dtcsCleared) "643 03 59 02 FF" else "643 07 59 02 FF 40 35 00 2F" // C0035 ABS example
            "241", "244", "24C" -> "NO DATA" // SW-CAN modules require single-wire CAN
            else -> "NO DATA"
        }
    }

    override suspend fun disconnect() {
        connected = false
    }
}
