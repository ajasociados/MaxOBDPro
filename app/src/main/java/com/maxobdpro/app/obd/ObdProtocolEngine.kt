package com.maxobdpro.app.obd

import com.maxobdpro.app.data.DtcDatabase
import com.maxobdpro.app.model.DtcCode
import com.maxobdpro.app.model.DtcState
import com.maxobdpro.app.model.FreezeFrameData
import com.maxobdpro.app.model.LivePid
import com.maxobdpro.app.model.ModuleStatus
import com.maxobdpro.app.model.ReadinessStatus
import com.maxobdpro.app.model.VehicleModule
import kotlin.math.roundToInt

class ObdProtocolEngine(
    private val transport: ObdTransport,
    private val dtcDatabase: DtcDatabase
) {

    data class InitResult(
        val adapterInfo: String,
        val batteryVoltage: String,
        val protocol: String,
        val vin: String
    )

    fun defaultColoradoModules(): List<VehicleModule> = listOf(
        VehicleModule("ECM", "Motor (ECM / PCM)", "ECM", "7E0", "7E8"),
        VehicleModule("TCM", "Transmisión (TCM)", "TCM", "7E1", "7E9"),
        VehicleModule("TCCM", "Caja Transferencia 4x4 (TCCM)", "4x4", "7E4", "7EC"),
        VehicleModule("EBCM", "Frenos ABS / Tracción (EBCM)", "ABS", "243", "643"),
        VehicleModule("SDM", "Bolsas de Aire (Airbag / SDM)", "SRS", "244", "644"),
        VehicleModule("BCM", "Módulo de Carrocería (BCM)", "BCM", "241", "641"),
        VehicleModule("IPC", "Tablero de Instrumentos (IPC)", "IPC", "24C", "64C"),
        VehicleModule("HMI", "Radio / Pantalla MyLink (HMI)", "HMI", "24F", "64F")
    )

    suspend fun initialize(): InitResult {
        val atz = transport.sendCommand("ATZ", 3000L)
        transport.sendCommand("ATE0")
        transport.sendCommand("ATL0")
        transport.sendCommand("ATS1")
        transport.sendCommand("ATH1")
        transport.sendCommand("ATSP0")

        val voltage = transport.sendCommand("ATRV").ifBlank { "--" }
        val protocol = transport.sendCommand("ATDP").ifBlank { "AUTO CAN" }
        val vin = readVin()

        return InitResult(
            adapterInfo = atz.lines().firstOrNull { it.isNotBlank() } ?: "ELM327 / MaxOBD",
            batteryVoltage = voltage,
            protocol = protocol,
            vin = vin
        )
    }

    suspend fun readVin(): String {
        restoreDefaultHeader()
        val raw = transport.sendCommand("0902", 3500L)
        val hexBytes = extractPayloadBytes(raw, "4902")
        if (hexBytes.size < 17) return "No disponible"
        // Skip first byte (number of items = 01) if present
        val startIdx = if (hexBytes.firstOrNull() == 0x01) 1 else 0
        val ascii = hexBytes.drop(startIdx)
            .filter { it in 0x30..0x5A }
            .take(17)
            .map { it.toChar() }
            .joinToString("")
        return if (ascii.length >= 11) ascii else "No disponible"
    }

    suspend fun readReadiness(): ReadinessStatus {
        restoreDefaultHeader()
        val raw = transport.sendCommand("0101")
        val bytes = extractPayloadBytes(raw, "4101")
        if (bytes.size < 4) return ReadinessStatus()
        val a = bytes[0]
        val milOn = (a and 0x80) != 0
        val dtcCount = a and 0x7F
        val b = bytes[1]
        val c = bytes[2]
        val d = bytes[3]
        var ready = 0
        var incomplete = 0
        val items = mutableListOf<com.maxobdpro.app.model.MonitorItem>()

        fun addMonitor(name: String, sup: Boolean, inc: Boolean) {
            if (sup) {
                if (!inc) ready++ else incomplete++
                items.add(com.maxobdpro.app.model.MonitorItem(name, true, !inc))
            }
        }

        addMonitor("Fallo de Encendido (Misfire)", (b and 0x01) != 0, (b and 0x10) != 0)
        addMonitor("Sistema de Combustible", (b and 0x02) != 0, (b and 0x20) != 0)
        addMonitor("Componentes Integrales", (b and 0x04) != 0, (b and 0x40) != 0)

        val sparkNames = listOf(
            "Catalizador",
            "Catalizador Calefactado",
            "Sistema EVAP",
            "Aire Secundario",
            "Refrigerante A/C",
            "Sensor de Oxígeno (O2)",
            "Calefactor Sensor O2",
            "Sistema EGR / VVT"
        )
        for (bit in 0..7) {
            val sup = (c and (1 shl bit)) != 0
            val inc = (d and (1 shl bit)) != 0
            addMonitor(sparkNames[bit], sup, inc)
        }
        return ReadinessStatus(milOn, dtcCount, ready, incomplete, items)
    }

    suspend fun scanAllModules(): List<VehicleModule> {
        val baseModules = defaultColoradoModules().toMutableList()

        // 1. Always read standard OBD-II Mode 03/07/0A for ECM
        val obdStored = readStandardObdDtcs("03", "43", DtcState.CONFIRMED, "ECM", "Motor (ECM / PCM)")
        val obdPending = readStandardObdDtcs("07", "47", DtcState.PENDING, "ECM", "Motor (ECM / PCM)")
        val obdPermanent = readStandardObdDtcs("0A", "4A", DtcState.PERMANENT, "ECM", "Motor (ECM / PCM)")
        val standardEcmDtcs = (obdStored + obdPending + obdPermanent).distinctBy { "${it.code}_${it.state}" }

        // 2. Probe each module via UDS 19 02 AF
        val results = mutableListOf<VehicleModule>()
        for (mod in baseModules) {
            transport.sendCommand("ATSH ${mod.txHeader}")
            transport.sendCommand("ATCRA ${mod.rxHeader}")
            val raw = transport.sendCommand("1902AF", 2200L)
            val upper = raw.uppercase()

            val updated = when {
                upper.contains("7F 19 33") || upper.contains("7F1933") ||
                    upper.contains("7F 19 31") || upper.contains("7F1931") -> {
                    mod.copy(
                        status = ModuleStatus.PROTECTED_GATEWAY,
                        rawNote = "Protegido por Gateway GM Global B / Acceso de seguridad"
                    )
                }
                upper.contains("NO DATA") || upper.contains("ERROR") || upper.isBlank() -> {
                    if (mod.id == "ECM") {
                        mod.copy(
                            status = if (standardEcmDtcs.isEmpty()) ModuleStatus.OK else ModuleStatus.FAULT,
                            dtcs = standardEcmDtcs,
                            rawNote = "Leído por protocolo OBD-II estándar"
                        )
                    } else {
                        mod.copy(
                            status = ModuleStatus.NO_RESPONSE,
                            rawNote = "Sin respuesta en CAN Alta Velocidad (puede requerir SW-CAN)"
                        )
                    }
                }
                else -> {
                    val udsDtcs = parseUds1902Dtcs(raw, mod)
                    val combined = if (mod.id == "ECM") {
                        (standardEcmDtcs + udsDtcs).distinctBy { it.code }
                    } else {
                        udsDtcs
                    }
                    mod.copy(
                        status = if (combined.isEmpty()) ModuleStatus.OK else ModuleStatus.FAULT,
                        dtcs = combined,
                        rawNote = if (combined.isEmpty()) "Sin códigos de falla" else "${combined.size} código(s) detectado(s)"
                    )
                }
            }
            results.add(updated)
        }

        restoreDefaultHeader()
        return results
    }

    suspend fun clearAllDtcs(): Boolean {
        restoreDefaultHeader()
        val resp = transport.sendCommand("04", 3500L).uppercase()
        // Also try UDS clear (14 FF FF FF) on ECM & TCM & TCCM
        for (hdr in listOf("7E0", "7E1", "7E4")) {
            transport.sendCommand("ATSH $hdr")
            transport.sendCommand("14FFFFFF", 1800L)
        }
        restoreDefaultHeader()
        return resp.contains("44") || !resp.contains("ERROR")
    }

    suspend fun readFreezeFrame(firstDtc: String): FreezeFrameData? {
        restoreDefaultHeader()
        val rpmBytes = extractPayloadBytes(transport.sendCommand("020C00"), "420C")
        val spdBytes = extractPayloadBytes(transport.sendCommand("020D00"), "420D")
        val ectBytes = extractPayloadBytes(transport.sendCommand("020500"), "4205")
        val loadBytes = extractPayloadBytes(transport.sendCommand("020400"), "4204")
        val stftBytes = extractPayloadBytes(transport.sendCommand("020600"), "4206")
        val ltftBytes = extractPayloadBytes(transport.sendCommand("020700"), "4207")
        val mapBytes = extractPayloadBytes(transport.sendCommand("020B00"), "420B")

        if (rpmBytes.isEmpty() && ectBytes.isEmpty() && spdBytes.isEmpty()) return null

        val rpm = if (rpmBytes.size >= 2) "${((rpmBytes[0] * 256 + rpmBytes[1]) / 4)}" else "--"
        val spd = if (spdBytes.isNotEmpty()) "${spdBytes[0]} km/h" else "--"
        val ect = if (ectBytes.isNotEmpty()) "${ectBytes[0] - 40} °C" else "--"
        val load = if (loadBytes.isNotEmpty()) "${(loadBytes[0] * 100.0 / 255.0).roundToInt()} %" else "--"
        val stft = if (stftBytes.isNotEmpty()) "%.1f %%".format((stftBytes[0] - 128) * 100.0 / 128.0) else "--"
        val ltft = if (ltftBytes.isNotEmpty()) "%.1f %%".format((ltftBytes[0] - 128) * 100.0 / 128.0) else "--"
        val map = if (mapBytes.isNotEmpty()) "${mapBytes[0]} kPa" else "--"

        return FreezeFrameData(
            dtcCode = firstDtc,
            rpm = "$rpm RPM",
            speedKmh = spd,
            coolantTempC = ect,
            engineLoadPct = load,
            shortFuelTrimPct = stft,
            longFuelTrimPct = ltft,
            mapKpa = map
        )
    }

    suspend fun pollLivePids(previous: List<LivePid>): List<LivePid> {
        restoreDefaultHeader()
        val prevMap = previous.associateBy { it.pid }

        suspend fun readPid(
            pid: String,
            nameEs: String,
            unit: String,
            minAlert: Double? = null,
            maxAlert: Double? = null,
            decoder: (List<Int>) -> Double?
        ): LivePid {
            val raw = transport.sendCommand("01$pid", 1200L)
            val bytes = extractPayloadBytes(raw, "41$pid")
            val old = prevMap[pid]
            val decoded = decoder(bytes)
            val value = decoded ?: old?.value ?: 0.0
            val formatted = if (decoded != null) {
                if (unit == "V" || unit == "%") "%.1f %s".format(value, unit) else "${value.roundToInt()} $unit"
            } else {
                old?.formattedValue ?: "--"
            }
            val newHistory = ((old?.history ?: emptyList()) + value.toFloat()).takeLast(30)
            return LivePid(
                pid = pid,
                nameEs = nameEs,
                unit = unit,
                value = value,
                formattedValue = formatted,
                minAlert = old?.minAlert ?: minAlert,
                maxAlert = old?.maxAlert ?: maxAlert,
                history = newHistory
            )
        }

        return listOf(
            readPid("0C", "Revoluciones (RPM)", "RPM", maxAlert = 6200.0) { b ->
                if (b.size >= 2) (b[0] * 256 + b[1]) / 4.0 else null
            },
            readPid("0D", "Velocidad", "km/h") { b ->
                if (b.isNotEmpty()) b[0].toDouble() else null
            },
            readPid("05", "Temp. Refrigerante", "°C", maxAlert = 108.0) { b ->
                if (b.isNotEmpty()) (b[0] - 40).toDouble() else null
            },
            readPid("0B", "Presión Admisión (MAP)", "kPa") { b ->
                if (b.isNotEmpty()) b[0].toDouble() else null
            },
            readPid("23", "Presión Riel Combustible (SIDI)", "kPa") { b ->
                if (b.size >= 2) (b[0] * 256 + b[1]) * 10.0 else null
            },
            readPid("0E", "Avance de Encendido", "°") { b ->
                if (b.isNotEmpty()) (b[0] / 2.0) - 64.0 else null
            },
            readPid("42", "Voltaje Módulo Control", "V", minAlert = 12.2, maxAlert = 15.2) { b ->
                if (b.size >= 2) (b[0] * 256 + b[1]) / 1000.0 else null
            },
            readPid("04", "Carga del Motor", "%") { b ->
                if (b.isNotEmpty()) b[0] * 100.0 / 255.0 else null
            },
            readPid("11", "Posición Acelerador", "%") { b ->
                if (b.isNotEmpty()) b[0] * 100.0 / 255.0 else null
            },
            readPid("06", "Ajuste Combustible Corto (STFT)", "%") { b ->
                if (b.isNotEmpty()) (b[0] - 128) * 100.0 / 128.0 else null
            },
            readPid("07", "Ajuste Combustible Largo (LTFT)", "%") { b ->
                if (b.isNotEmpty()) (b[0] - 128) * 100.0 / 128.0 else null
            },
            readPid("0F", "Temp. Aire Admisión", "°C") { b ->
                if (b.isNotEmpty()) (b[0] - 40).toDouble() else null
            }
        )
    }

    private suspend fun restoreDefaultHeader() {
        transport.sendCommand("ATAR")
        transport.sendCommand("ATSH 7DF")
    }

    private suspend fun readStandardObdDtcs(
        cmd: String,
        expectedPrefix: String,
        state: DtcState,
        moduleId: String,
        moduleName: String
    ): List<DtcCode> {
        val raw = transport.sendCommand(cmd, 2500L)
        val bytes = extractPayloadBytes(raw, expectedPrefix)
        if (bytes.isEmpty()) return emptyList()

        // Skip count byte if CAN ISO-TP format (e.g. 43 02 02 99 01 71)
        val dtcBytes = if (bytes.size % 2 == 1) bytes.drop(1) else bytes
        val list = mutableListOf<DtcCode>()
        var i = 0
        while (i + 1 < dtcBytes.size) {
            val b1 = dtcBytes[i]
            val b2 = dtcBytes[i + 1]
            if (b1 != 0 || b2 != 0) {
                val code = decodeDtcBytes(b1, b2)
                list.add(
                    DtcCode(
                        code = code,
                        moduleId = moduleId,
                        moduleName = moduleName,
                        state = state,
                        info = dtcDatabase.lookup(code)
                    )
                )
            }
            i += 2
        }
        return list
    }

    private fun parseUds1902Dtcs(raw: String, module: VehicleModule): List<DtcCode> {
        val bytes = extractPayloadBytes(raw, "5902")
        if (bytes.size < 4) return emptyList()
        // First byte after 59 02 is statusAvailabilityMask; each DTC record is 4 bytes (3 DTC bytes + 1 status)
        val list = mutableListOf<DtcCode>()
        var i = 1
        while (i + 3 < bytes.size) {
            val b1 = bytes[i]
            val b2 = bytes[i + 1]
            if (b1 != 0 || b2 != 0) {
                val code = decodeDtcBytes(b1, b2)
                list.add(
                    DtcCode(
                        code = code,
                        moduleId = module.id,
                        moduleName = module.nameEs,
                        state = DtcState.STORED,
                        info = dtcDatabase.lookup(code)
                    )
                )
            }
            i += 4
        }
        return list
    }

    private fun decodeDtcBytes(b1: Int, b2: Int): String {
        val prefixChar = when ((b1 shr 6) and 0x03) {
            0 -> 'P'
            1 -> 'C'
            2 -> 'B'
            else -> 'U'
        }
        val d1 = (b1 shr 4) and 0x03
        val d2 = b1 and 0x0F
        val d3 = (b2 shr 4) and 0x0F
        val d4 = b2 and 0x0F
        return "$prefixChar$d1${d2.toString(16).uppercase()}${d3.toString(16).uppercase()}${d4.toString(16).uppercase()}"
    }

    private fun extractPayloadBytes(raw: String, serviceHeaderHex: String): List<Int> {
        // Strip CAN 11-bit IDs (3-char hex like 7E8) and ISO-TP consecutive frame markers (21, 22, ...)
        val cleanBytes = mutableListOf<Int>()
        for (line in raw.uppercase().lines()) {
            val parts = line.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.isEmpty()) continue
            val withoutCanId = if (parts[0].length == 3 && parts[0].all { it in '0'..'9' || it in 'A'..'F' }) {
                parts.drop(1)
            } else {
                parts
            }
            val hexOnly = withoutCanId.filter { it.length == 2 && it.all { ch -> ch in '0'..'9' || ch in 'A'..'F' } }
                .map { it.toInt(16) }
            if (hexOnly.isEmpty()) continue
            val strippedIsoTp = when {
                hexOnly.size >= 3 && (hexOnly[0] and 0xF0) == 0x10 -> hexOnly.drop(2) // First Frame: 10 LL
                hexOnly.size >= 2 && (hexOnly[0] and 0xF0) == 0x20 -> hexOnly.drop(1) // Consecutive Frame: 21..2F
                hexOnly.size >= 2 && hexOnly[0] in 1..7 -> hexOnly.drop(1)            // Single Frame: 01..07
                else -> hexOnly
            }
            cleanBytes.addAll(strippedIsoTp)
        }

        if (serviceHeaderHex.length == 2) {
            val h1 = serviceHeaderHex.toInt(16)
            val idx = cleanBytes.indexOf(h1)
            return if (idx >= 0) cleanBytes.drop(idx + 1) else emptyList()
        }

        if (serviceHeaderHex.length >= 4) {
            val h1 = serviceHeaderHex.substring(0, 2).toInt(16)
            val h2 = serviceHeaderHex.substring(2, 4).toInt(16)
            for (idx in 0 until cleanBytes.size - 1) {
                if (cleanBytes[idx] == h1 && cleanBytes[idx + 1] == h2) {
                    return cleanBytes.drop(idx + 2)
                }
            }
        }
        return emptyList()
    }
}
