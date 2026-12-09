package com.maxobdpro.app.model

enum class ModuleStatus {
    NOT_SCANNED,
    OK,
    FAULT,
    PROTECTED_GATEWAY,
    NO_RESPONSE
}

enum class DtcSeverity {
    INFO,
    WARNING,
    CRITICAL
}

enum class DtcState(val labelEs: String) {
    CONFIRMED("Confirmado"),
    PENDING("Pendiente"),
    PERMANENT("Permanente"),
    STORED("Almacenado")
}

data class DtcInfo(
    val code: String,
    val titleEs: String,
    val descriptionEs: String,
    val possibleCauses: List<String>,
    val recommendedChecks: List<String>,
    val severity: DtcSeverity = DtcSeverity.WARNING
)

data class DtcCode(
    val code: String,
    val moduleId: String,
    val moduleName: String,
    val state: DtcState,
    val info: DtcInfo
)

data class VehicleModule(
    val id: String,
    val nameEs: String,
    val shortName: String,
    val txHeader: String,
    val rxHeader: String,
    val status: ModuleStatus = ModuleStatus.NOT_SCANNED,
    val dtcs: List<DtcCode> = emptyList(),
    val rawNote: String = ""
)

data class LivePid(
    val pid: String,
    val nameEs: String,
    val unit: String,
    val value: Double,
    val formattedValue: String,
    val minAlert: Double? = null,
    val maxAlert: Double? = null,
    val history: List<Float> = emptyList()
) {
    val isAlertTriggered: Boolean
        get() = (minAlert != null && value < minAlert) || (maxAlert != null && value > maxAlert)
}

data class FreezeFrameData(
    val dtcCode: String = "",
    val rpm: String = "--",
    val speedKmh: String = "--",
    val coolantTempC: String = "--",
    val engineLoadPct: String = "--",
    val shortFuelTrimPct: String = "--",
    val longFuelTrimPct: String = "--",
    val mapKpa: String = "--"
)

data class MonitorItem(
    val nameEs: String,
    val supported: Boolean,
    val ready: Boolean
)

data class ReadinessStatus(
    val milOn: Boolean = false,
    val dtcCount: Int = 0,
    val monitorsReady: Int = 0,
    val monitorsIncomplete: Int = 0,
    val items: List<MonitorItem> = emptyList()
)

data class VehicleProfile(
    val make: String = "Chevrolet",
    val model: String = "Colorado Z71 Extended 4x4 (USA)",
    val year: String = "2016",
    val engine: String = "3.6L V6 LFX Gasolina (SIDI/VVT)",
    val vin: String = "1GCGTDE31G1366280",
    val protocol: String = "--",
    val batteryVoltage: String = "--"
)

data class DiscoveredDevice(
    val name: String,
    val address: String,
    val isBle: Boolean,
    val isPaired: Boolean
)

data class DiagnosticReport(
    val generatedAt: String,
    val vehicle: VehicleProfile,
    val adapterName: String,
    val readiness: ReadinessStatus,
    val modules: List<VehicleModule>,
    val freezeFrame: FreezeFrameData?,
    val liveSnapshot: List<LivePid>
)
