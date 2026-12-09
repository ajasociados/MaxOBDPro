package com.maxobdpro.app.ui

import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maxobdpro.app.data.DatabaseUpdateStatus
import com.maxobdpro.app.data.DtcDatabase
import com.maxobdpro.app.data.VehicleLookupRepository
import com.maxobdpro.app.data.VehicleSearchResult
import com.maxobdpro.app.model.DiagnosticReport
import com.maxobdpro.app.model.DiscoveredDevice
import com.maxobdpro.app.model.FreezeFrameData
import com.maxobdpro.app.model.LivePid
import com.maxobdpro.app.model.ModuleStatus
import com.maxobdpro.app.model.ReadinessStatus
import com.maxobdpro.app.model.VehicleModule
import com.maxobdpro.app.model.VehicleProfile
import com.maxobdpro.app.obd.BleObdTransport
import com.maxobdpro.app.obd.BluetoothClassicTransport
import com.maxobdpro.app.obd.ObdProtocolEngine
import com.maxobdpro.app.obd.ObdTransport
import com.maxobdpro.app.obd.SimulatorObdTransport
import com.maxobdpro.app.report.ReportGenerator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ScannerUiState(
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val isScanningBt: Boolean = false,
    val isScanningModules: Boolean = false,
    val isLivePolling: Boolean = false,
    val isUpdatingDb: Boolean = false,
    val adapterName: String = "Sin conectar",
    val statusMessage: String = "Conecta tu escáner MaxOBD por Bluetooth o usa el Modo Simulador.",
    val vehicle: VehicleProfile = VehicleProfile(),
    val readiness: ReadinessStatus = ReadinessStatus(),
    val discoveredDevices: List<DiscoveredDevice> = emptyList(),
    val modules: List<VehicleModule> = emptyList(),
    val freezeFrame: FreezeFrameData? = null,
    val livePids: List<LivePid> = emptyList(),
    val dbStatus: DatabaseUpdateStatus = DatabaseUpdateStatus(0, "", ""),
    val dbFeedUrl: String = "https://raw.githubusercontent.com/mytrile/obd-trouble-codes/master/obd-trouble-codes.json",
    val latestReportText: String = "",
    val batteryCheckSummary: String = "Sin probar aún",
    val zeroToHundredSec: String = "--",
    val isMeasuringZeroToHundred: Boolean = false,
    val isSearchingVehicles: Boolean = false,
    val vehicleSearchResults: List<VehicleSearchResult> = VehicleLookupRepository.searchLocalCatalog(""),
    val savedPdfNames: List<String> = emptyList()
)

class ScannerViewModel(app: Application) : AndroidViewModel(app) {

    private val dtcDb = DtcDatabase(app)
    private val reportPrefs = app.getSharedPreferences("last_report_prefs", Context.MODE_PRIVATE)
    private val btManager = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val btAdapter = btManager?.adapter

    private var transport: ObdTransport? = null
    private var engine: ObdProtocolEngine? = null
    private var liveJob: Job? = null
    private var bleScanCallback: ScanCallback? = null

    private val _uiState = MutableStateFlow(
        ScannerUiState(
            dbStatus = dtcDb.getStatus(),
            latestReportText = reportPrefs.getString("last_report", "") ?: "",
            savedPdfNames = ReportGenerator.listSavedPdfs(app).map { it.name }
        )
    )
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    @SuppressLint("MissingPermission")
    fun refreshBluetoothDevices() {
        try {
            val adapter = btAdapter
            if (adapter == null || !adapter.isEnabled) {
                _uiState.update { it.copy(statusMessage = "Activa el Bluetooth en tu teléfono para buscar el MaxOBD.") }
                return
            }

        val paired = adapter.bondedDevices.orEmpty().map { dev ->
            DiscoveredDevice(
                name = dev.name ?: "Dispositivo BT",
                address = dev.address,
                isBle = false,
                isPaired = true
            )
        }
        _uiState.update {
            it.copy(
                discoveredDevices = paired,
                isScanningBt = true,
                statusMessage = "Buscando dispositivos Bluetooth / BLE..."
            )
        }

        val scanner = adapter.bluetoothLeScanner
        if (scanner != null) {
            bleScanCallback?.let { runCatching { scanner.stopScan(it) } }
            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    runCatching {
                        val dev = result.device ?: return
                        val name = dev.name ?: result.scanRecord?.deviceName ?: return
                        val entry = DiscoveredDevice(
                            name = name,
                            address = dev.address,
                            isBle = true,
                            isPaired = false
                        )
                        _uiState.update { state ->
                            if (state.discoveredDevices.any { it.address == entry.address && it.isBle }) {
                                state
                            } else {
                                state.copy(discoveredDevices = state.discoveredDevices + entry)
                            }
                        }
                    }
                }
            }
            bleScanCallback = callback
            runCatching { scanner.startScan(callback) }
            viewModelScope.launch {
                delay(7000)
                runCatching { scanner.stopScan(callback) }
                _uiState.update { it.copy(isScanningBt = false) }
            }
        } else {
            _uiState.update { it.copy(isScanningBt = false) }
        }
        } catch (t: Throwable) {
            _uiState.update {
                it.copy(
                    isScanningBt = false,
                    statusMessage = "Error Bluetooth: ${t.message ?: "Verifica permisos Bluetooth"}"
                )
            }
        }
    }

    fun connectSimulator() {
        connectWithTransport(SimulatorObdTransport())
    }

    fun connectDevice(device: DiscoveredDevice) {
        val adapter = btAdapter ?: return
        val ctx = getApplication<Application>()
        val selected = if (device.isBle) {
            BleObdTransport(ctx, adapter, device.address, device.name)
        } else {
            BluetoothClassicTransport(adapter, device.address, device.name)
        }
        connectWithTransport(selected)
    }

    private fun connectWithTransport(newTransport: ObdTransport) {
        viewModelScope.launch {
            try {
                stopLivePolling()
                runCatching { transport?.disconnect() }
                _uiState.update { it.copy(isConnecting = true, statusMessage = "Conectando con ${newTransport.connectionName}...") }

                val connResult = newTransport.connect()
                if (connResult.isFailure) {
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            isConnected = false,
                            statusMessage = "Error de conexión: ${connResult.exceptionOrNull()?.message ?: "No disponible"}"
                        )
                    }
                    return@launch
                }

                transport = newTransport
                val proto = ObdProtocolEngine(newTransport, dtcDb)
                engine = proto

                val init = proto.initialize()
                val readiness = proto.readReadiness()
                val initialModules = proto.defaultColoradoModules()

                _uiState.update { state ->
                    state.copy(
                        isConnecting = false,
                        isConnected = true,
                        adapterName = "${newTransport.connectionName} (${init.adapterInfo})",
                        vehicle = state.vehicle.copy(
                            vin = if (init.vin == "No disponible") state.vehicle.vin else init.vin,
                            protocol = init.protocol,
                            batteryVoltage = init.batteryVoltage
                        ),
                        readiness = readiness,
                        modules = initialModules,
                        statusMessage = "Conectado. Escaneando módulos..."
                    )
                }
                scanAllModules()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        isConnected = false,
                        statusMessage = "Error al conectar: ${t.message ?: t.javaClass.simpleName}"
                    )
                }
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            stopLivePolling()
            transport?.disconnect()
            transport = null
            engine = null
            _uiState.update {
                it.copy(
                    isConnected = false,
                    adapterName = "Sin conectar",
                    statusMessage = "Desconectado."
                )
            }
        }
    }

    fun scanAllModules() {
        val eng = engine ?: return
        viewModelScope.launch {
            try {
                _uiState.update { it.copy(isScanningModules = true, statusMessage = "Escaneando computadoras del vehículo...") }
                val scanned = eng.scanAllModules()
                val readiness = eng.readReadiness()
                val firstDtc = scanned.flatMap { it.dtcs }.firstOrNull()?.code
                val ff = if (firstDtc != null) eng.readFreezeFrame(firstDtc) else null

                val faultCount = scanned.sumOf { it.dtcs.size }
                val okCount = scanned.count { it.status == ModuleStatus.OK }

                _uiState.update { state ->
                    state.copy(
                        isScanningModules = false,
                        modules = scanned,
                        readiness = readiness,
                        freezeFrame = ff,
                        statusMessage = "Escaneo completo: $okCount módulos OK, $faultCount código(s) de falla."
                    )
                }
                rebuildReportText()
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isScanningModules = false,
                        statusMessage = "Error durante escaneo: ${t.message ?: t.javaClass.simpleName}"
                    )
                }
            }
        }
    }

    fun clearAllDtcs() {
        val eng = engine ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Borrando códigos de falla...") }
            val ok = eng.clearAllDtcs()
            delay(400)
            scanAllModules()
            _uiState.update {
                it.copy(
                    statusMessage = if (ok) "Códigos borrados. Re-escaneado completado." else "No se pudo confirmar el borrado."
                )
            }
        }
    }

    fun toggleLivePolling() {
        if (_uiState.value.isLivePolling) {
            stopLivePolling()
        } else {
            startLivePolling()
        }
    }

    private fun startLivePolling() {
        val eng = engine ?: return
        liveJob?.cancel()
        _uiState.update { it.copy(isLivePolling = true) }
        liveJob = viewModelScope.launch {
            while (isActive) {
                val updated = eng.pollLivePids(_uiState.value.livePids)
                _uiState.update { it.copy(livePids = updated) }
                rebuildReportText()
                delay(550)
            }
        }
    }

    private fun stopLivePolling() {
        liveJob?.cancel()
        liveJob = null
        _uiState.update { it.copy(isLivePolling = false) }
    }

    fun updateVehicleInfo(make: String, model: String, year: String) {
        _uiState.update {
            it.copy(vehicle = it.vehicle.copy(make = make, model = model, year = year))
        }
        rebuildReportText()
    }

    fun selectVehicleProfile(profile: VehicleProfile) {
        _uiState.update {
            it.copy(
                vehicle = profile.copy(
                    protocol = it.vehicle.protocol,
                    batteryVoltage = it.vehicle.batteryVoltage
                ),
                statusMessage = "Vehículo activo: ${profile.year} ${profile.make} ${profile.model}"
            )
        }
        rebuildReportText()
    }

    fun searchVehicleByVin(vin: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSearchingVehicles = true, statusMessage = "Buscando VIN en NHTSA vPIC...") }
            val res = VehicleLookupRepository.decodeVinNhtsa(vin)
            res.onSuccess { found ->
                _uiState.update {
                    it.copy(
                        isSearchingVehicles = false,
                        vehicleSearchResults = listOf(found) + VehicleLookupRepository.searchLocalCatalog(""),
                        statusMessage = "VIN encontrado (${found.sourceName}): ${found.profile.year} ${found.profile.make} ${found.profile.model}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSearchingVehicles = false,
                        statusMessage = "Error buscando VIN: ${err.message}"
                    )
                }
            }
        }
    }

    fun searchVehicleMultiSource(make: String, year: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSearchingVehicles = true, statusMessage = "Consultando NHTSA, CarQuery y Catálogo Local...") }
            val local = VehicleLookupRepository.searchLocalCatalog(make)
            val nhtsa = VehicleLookupRepository.searchModelsNhtsa(make, year).getOrDefault(emptyList())
            val carQuery = VehicleLookupRepository.searchModelsCarQuery(make, year).getOrDefault(emptyList())

            val combined = (nhtsa + carQuery + local).distinctBy {
                "${it.profile.make.lowercase()}_${it.profile.model.lowercase()}_${it.profile.year}"
            }
            _uiState.update {
                it.copy(
                    isSearchingVehicles = false,
                    vehicleSearchResults = combined,
                    statusMessage = "Encontrados ${combined.size} vehículo(s) en 3 fuentes."
                )
            }
        }
    }

    fun updateDbFeedUrl(url: String) {
        _uiState.update { it.copy(dbFeedUrl = url) }
    }

    fun checkOnlineUpdates() {
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingDb = true, statusMessage = "Conectando a Internet para actualizar base DTC...") }
            val res = dtcDb.updateFromInternet(_uiState.value.dbFeedUrl)
            res.onSuccess { status ->
                _uiState.update {
                    it.copy(
                        isUpdatingDb = false,
                        dbStatus = status,
                        statusMessage = "Base actualizada: ${status.totalCodes} códigos disponibles."
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isUpdatingDb = false,
                        statusMessage = "Error al actualizar por Internet: ${err.message}"
                    )
                }
            }
        }
    }

    fun runBatteryHealthCheck() {
        val eng = engine ?: return
        viewModelScope.launch {
            try {
                _uiState.update { it.copy(statusMessage = "Midiendo voltaje de batería y alternador...") }
                val pids = eng.pollLivePids(_uiState.value.livePids)
                val v = pids.firstOrNull { it.pid == "42" }?.value ?: 0.0
                val summary = when {
                    v <= 0.1 -> "No se pudo leer el voltaje del módulo."
                    v < 11.9 -> "CRÍTICO (%.2f V): Batería muy descargada o dañada.".format(v)
                    v in 11.9..12.7 -> "MOTOR APAGADO OK (%.2f V): Batería en rango normal en reposo.".format(v)
                    v in 12.71..13.2 -> "CARGA BAJA (%.2f V): Si el motor está encendido, revisa el alternador.".format(v)
                    v in 13.21..14.8 -> "EXCELENTE (%.2f V): Alternador cargando correctamente.".format(v)
                    else -> "SOBRECARGA (%.2f V): Regulador de voltaje alto, revisar alternador.".format(v)
                }
                _uiState.update {
                    it.copy(
                        livePids = pids,
                        batteryCheckSummary = summary,
                        vehicle = it.vehicle.copy(batteryVoltage = "%.2fV".format(v)),
                        statusMessage = "Chequeo de batería completado."
                    )
                }
            } catch (t: Throwable) {
                _uiState.update { it.copy(statusMessage = "Error midiendo batería: ${t.message}") }
            }
        }
    }

    fun toggleZeroToHundredTest() {
        val eng = engine ?: return
        if (_uiState.value.isMeasuringZeroToHundred) {
            _uiState.update { it.copy(isMeasuringZeroToHundred = false, statusMessage = "Prueba 0–100 km/h detenida.") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMeasuringZeroToHundred = true,
                    zeroToHundredSec = "Esperando arranque...",
                    statusMessage = "Acelera desde 0 km/h para medir 0–100 km/h."
                )
            }
            var startMs = 0L
            while (_uiState.value.isMeasuringZeroToHundred) {
                val pids = eng.pollLivePids(_uiState.value.livePids)
                val spd = pids.firstOrNull { it.pid == "0D" }?.value ?: 0.0
                if (startMs == 0L && spd >= 3.0) {
                    startMs = System.currentTimeMillis()
                    _uiState.update { it.copy(zeroToHundredSec = "Midiendo...") }
                } else if (startMs > 0L) {
                    val elapsed = (System.currentTimeMillis() - startMs) / 1000.0
                    if (spd >= 100.0) {
                        _uiState.update {
                            it.copy(
                                isMeasuringZeroToHundred = false,
                                zeroToHundredSec = "%.2f seg".format(elapsed),
                                livePids = pids,
                                statusMessage = "¡0–100 km/h completado en %.2f seg!".format(elapsed)
                            )
                        }
                        break
                    } else {
                        _uiState.update { it.copy(zeroToHundredSec = "%.1f seg (%.0f km/h)".format(elapsed, spd), livePids = pids) }
                    }
                } else {
                    _uiState.update { it.copy(livePids = pids) }
                }
                delay(200)
            }
        }
    }

    fun buildCurrentReport(): DiagnosticReport {
        val state = _uiState.value
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        return DiagnosticReport(
            generatedAt = now,
            vehicle = state.vehicle,
            adapterName = state.adapterName,
            readiness = state.readiness,
            modules = state.modules,
            freezeFrame = state.freezeFrame,
            liveSnapshot = state.livePids
        )
    }

    fun rebuildReportText(): String {
        val state = _uiState.value
        if (state.modules.isEmpty() && !state.isConnected && state.latestReportText.isNotBlank()) {
            return state.latestReportText
        }
        val txt = ReportGenerator.buildRepairPromptText(buildCurrentReport())
        reportPrefs.edit().putString("last_report", txt).apply()
        _uiState.update { it.copy(latestReportText = txt) }
        return txt
    }

    fun savePdfReport(): Result<String> = runCatching {
        val ctx = getApplication<Application>()
        val pdfFile = ReportGenerator.exportPdf(ctx, buildCurrentReport())
        val savedPath = runCatching { ReportGenerator.savePdfToDownloads(ctx, pdfFile) }
            .getOrDefault("Memoria interna/${pdfFile.name}")
        val list = ReportGenerator.listSavedPdfs(ctx).map { it.name }
        _uiState.update {
            it.copy(
                savedPdfNames = list,
                statusMessage = "PDF guardado en $savedPath"
            )
        }
        savedPath
    }

    fun createPdfShareIntent(existingFileName: String? = null): Intent {
        val ctx = getApplication<Application>()
        val pdfFile = if (existingFileName != null) {
            ReportGenerator.listSavedPdfs(ctx).firstOrNull { it.name == existingFileName }
                ?: ReportGenerator.exportPdf(ctx, buildCurrentReport())
        } else {
            ReportGenerator.exportPdf(ctx, buildCurrentReport())
        }
        _uiState.update { it.copy(savedPdfNames = ReportGenerator.listSavedPdfs(ctx).map { f -> f.name }) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", pdfFile)
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Reporte AutoDiag Pro - ${_uiState.value.vehicle.model}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopLivePolling()
        viewModelScope.launch { transport?.disconnect() }
    }
}
