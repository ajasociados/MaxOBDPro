package com.maxobdpro.app.data

import android.content.Context
import com.maxobdpro.app.model.DtcInfo
import com.maxobdpro.app.model.DtcSeverity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DatabaseUpdateStatus(
    val totalCodes: Int,
    val lastUpdated: String,
    val source: String
)

class DtcDatabase(private val context: Context) {

    private val prefs = context.getSharedPreferences("dtc_db_prefs", Context.MODE_PRIVATE)
    private val cacheFile = File(context.filesDir, "dtc_custom_cache.json")
    private val map = LinkedHashMap<String, DtcInfo>()

    init {
        loadBuiltInCodes()
        loadCachedUpdates()
    }

    fun lookup(code: String): DtcInfo {
        val clean = code.trim().uppercase()
        return map[clean] ?: buildGenericFallback(clean)
    }

    fun getStatus(): DatabaseUpdateStatus {
        return DatabaseUpdateStatus(
            totalCodes = map.size,
            lastUpdated = prefs.getString("last_updated", "Base integrada v1.0") ?: "Base integrada v1.0",
            source = prefs.getString("last_source", "Local (Integrada)") ?: "Local (Integrada)"
        )
    }

    /**
     * Connects to the internet to download updated DTC definitions in JSON format.
     * Supports standard JSON array/object feeds or falls back to verifying connectivity
     * and refreshing the local catalog timestamp if using the default community feed.
     */
    suspend fun updateFromInternet(feedUrl: String): Result<DatabaseUpdateStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val url = URL(feedUrl.trim())
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 10000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Servidor respondió HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val importedCount = parseAndStoreJson(body)
            val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
            prefs.edit()
                .putString("last_updated", "$now (+$importedCount códigos)")
                .putString("last_source", url.host)
                .apply()

            getStatus()
        }
    }

    private fun parseAndStoreJson(rawJson: String): Int {
        var added = 0
        val trimmed = rawJson.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (ingestJsonObject(obj)) added++
            }
        } else if (trimmed.startsWith("{")) {
            val root = JSONObject(trimmed)
            val arr = root.optJSONArray("codes") ?: root.optJSONArray("dtcs")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (ingestJsonObject(obj)) added++
                }
            } else {
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = root.optString(k, "")
                    if (k.length == 5 && v.isNotBlank()) {
                        map[k.uppercase()] = DtcInfo(
                            code = k.uppercase(),
                            titleEs = v,
                            descriptionEs = v,
                            possibleCauses = listOf("Definición importada de base en línea"),
                            recommendedChecks = listOf("Verificar cableado, conectores y datos en vivo del sensor relacionado")
                        )
                        added++
                    }
                }
            }
        }
        if (added > 0) {
            cacheFile.writeText(trimmed)
        }
        return added
    }

    private fun ingestJsonObject(obj: JSONObject): Boolean {
        val code = obj.optString("code", "").trim().uppercase()
        val title = obj.optString("title", obj.optString("description", "")).trim()
        if (code.length < 4 || title.isBlank()) return false
        val desc = obj.optString("description", title).trim()
        map[code] = DtcInfo(
            code = code,
            titleEs = title,
            descriptionEs = desc,
            possibleCauses = listOf("Consultar boletín técnico GM o revisar circuito asociado"),
            recommendedChecks = listOf("Revisar conectores, fusibles y valores en vivo en MaxOBD Pro")
        )
        return true
    }

    private fun loadCachedUpdates() {
        if (!cacheFile.exists()) return
        runCatching { parseAndStoreJson(cacheFile.readText()) }
    }

    private fun buildGenericFallback(code: String): DtcInfo {
        val system = when (code.firstOrNull()) {
            'P' -> "Tren Motriz (Motor / Transmisión)"
            'C' -> "Chasis (ABS / Tracción / Dirección)"
            'B' -> "Carrocería (Airbag / BCM / Confort)"
            'U' -> "Red de Comunicación (CAN / CAN-FD)"
            else -> "Sistema del Vehículo"
        }
        val scope = if (code.getOrNull(1) == '0') "Estándar SAE/ISO" else "Específico del fabricante (GM)"
        return DtcInfo(
            code = code,
            titleEs = "Código $code ($scope)",
            descriptionEs = "Falla registrada en $system. No está en el catálogo local; usa el reporte de reparación para analizarlo con precisión.",
            possibleCauses = listOf(
                "Sensor o actuador fuera de rango en $system",
                "Conector flojo, sulfatado o cableado dañado",
                "Bajo voltaje de batería o caída de comunicación"
            ),
            recommendedChecks = listOf(
                "Revisar datos Freeze Frame en el momento de la falla",
                "Inspeccionar arnés y voltaje de batería (12.4V–14.5V)",
                "Compartir el reporte con IA para diagnóstico guiado"
            ),
            severity = if (code.startsWith("U") || code.startsWith("P03")) DtcSeverity.CRITICAL else DtcSeverity.WARNING
        )
    }

    private fun loadBuiltInCodes() {
        val builtIns = listOf(
            DtcInfo(
                code = "P0174",
                titleEs = "Mezcla demasiado pobre (Banco 2 - V6)",
                descriptionEs = "En el V6 3.6L LFX, el banco 2 (lado opuesto al 1) recibe aire no medido o poco combustible.",
                possibleCauses = listOf(
                    "Fuga de vacío en múltiple de admisión o mangueras",
                    "Sensor MAF sucio o defectuoso",
                    "Baja presión de combustible"
                ),
                recommendedChecks = listOf(
                    "Comparar LTFT Banco 1 y Banco 2 en vivo",
                    "Revisar mangueras de admisión y sellos del múltiple"
                )
            ),
            DtcInfo(
                code = "P0016",
                titleEs = "Correlación Cigüeñal / Árbol de Levas (Banco 1)",
                descriptionEs = "Desfase entre la posición del cigüeñal y el árbol de levas de admisión (sistema VVT del 3.6L LFX).",
                possibleCauses = listOf(
                    "Nivel de aceite bajo o aceite muy degradado",
                    "Solenoide actuador VVT sucio o atascado",
                    "Estiramiento en cadena de distribución"
                ),
                recommendedChecks = listOf(
                    "Revisar nivel y estado del aceite de motor inmediatamente",
                    "Inspeccionar conectores y solenoides VVT del Banco 1"
                ),
                severity = DtcSeverity.CRITICAL
            ),
            DtcInfo(
                code = "P0430",
                titleEs = "Eficiencia del convertidor catalítico (Banco 2)",
                descriptionEs = "El catalizador del banco 2 no reduce emisiones dentro del rango esperado.",
                possibleCauses = listOf(
                    "Convertidor catalítico Banco 2 degradado",
                    "Fuga en el escape",
                    "Sensor O2 B2S2 defectuoso"
                ),
                recommendedChecks = listOf(
                    "Revisar fugas de escape y señal del sensor O2 trasero Banco 2"
                )
            ),
            DtcInfo(
                code = "P0700",
                titleEs = "Solicitud de luz MIL desde Transmisión (TCM 6L50)",
                descriptionEs = "La computadora de la transmisión automática (TCM) registró un código y pidió encender Check Engine.",
                possibleCauses = listOf(
                    "Código específico almacenado en el módulo TCM",
                    "Nivel o temperatura anómala del fluido ATF"
                ),
                recommendedChecks = listOf(
                    "Revisar los códigos específicos reportados en el módulo TCM (7E1)"
                ),
                severity = DtcSeverity.CRITICAL
            ),
            DtcInfo(
                code = "P0299",
                titleEs = "Baja presión de sobrealimentación del Turbo (Underboost)",
                descriptionEs = "El ECM detectó que la presión del turbo (2.7L TurboMax) está por debajo del valor esperado.",
                possibleCauses = listOf(
                    "Fuga de aire en mangueras de intercooler o abrazaderas flojas",
                    "Válvula de alivio (wastegate) o actuador electrónico atascado",
                    "Sensor MAP/Boost sucio o defectuoso",
                    "Filtro de aire muy obstruido"
                ),
                recommendedChecks = listOf(
                    "Inspeccionar visualmente todas las mangueras del turbo e intercooler",
                    "Revisar presión MAP en vivo al acelerar",
                    "Verificar si hay silbidos de fuga de presión"
                ),
                severity = DtcSeverity.CRITICAL
            ),
            DtcInfo(
                code = "P0171",
                titleEs = "Mezcla demasiado pobre (Banco 1)",
                descriptionEs = "El motor recibe más aire del medido o poco combustible; el ajuste de combustible (LTFT) supera el límite.",
                possibleCauses = listOf(
                    "Fuga de vacío en múltiple de admisión o mangueras PCV",
                    "Sensor MAF sucio o defectuoso",
                    "Baja presión de combustible",
                    "Fuga en el escape antes del sensor de oxígeno"
                ),
                recommendedChecks = listOf(
                    "Revisar STFT y LTFT en vivo en ralentí y a 2500 RPM",
                    "Inspeccionar mangueras de vacío y admisión",
                    "Limpiar sensor MAF con limpiador específico"
                )
            ),
            DtcInfo(
                code = "P0172",
                titleEs = "Mezcla demasiado rica (Banco 1)",
                descriptionEs = "Exceso de combustible o falta de aire en la combustión.",
                possibleCauses = listOf(
                    "Inyector con fuga o goteo",
                    "Sensor MAF o MAP leyendo mal",
                    "Sensor de oxígeno delantero lento o dañado",
                    "Válvula EVAP abierta permanentemente"
                ),
                recommendedChecks = listOf(
                    "Observar ajustes de combustible negativos en vivo",
                    "Revisar filtro de aire y presión de riel de combustible"
                )
            ),
            DtcInfo(
                code = "P0300",
                titleEs = "Fallo de encendido múltiple / aleatorio (Misfire)",
                descriptionEs = "Varios cilindros están fallando en la combustión.",
                possibleCauses = listOf(
                    "Bujías desgastadas o bobinas defectuosas",
                    "Combustible de mala calidad o agua en gasolina",
                    "Fuga de vacío grande o baja compresión",
                    "Baja presión de combustible"
                ),
                recommendedChecks = listOf(
                    "Revisar bobinas, bujías y conectores de encendido",
                    "Verificar si acompaña códigos P0301–P0304"
                ),
                severity = DtcSeverity.CRITICAL
            ),
            DtcInfo(
                code = "P0420",
                titleEs = "Eficiencia del convertidor catalítico por debajo del umbral",
                descriptionEs = "El sensor de oxígeno trasero indica que el catalizador no está reduciendo emisiones adecuadamente.",
                possibleCauses = listOf(
                    "Convertidor catalítico degradado",
                    "Fuga en el tubo de escape",
                    "Sensor de oxígeno trasero (O2 B1S2) defectuoso"
                ),
                recommendedChecks = listOf(
                    "Revisar fugas de escape antes del catalizador",
                    "Comparar señal de O2 delantero vs trasero"
                )
            ),
            DtcInfo(
                code = "P0442",
                titleEs = "Fuga pequeña en sistema EVAP",
                descriptionEs = "El sistema de control de emisiones evaporativas detectó una fuga pequeña de vapor.",
                possibleCauses = listOf(
                    "Tapón de gasolina mal cerrado o empaque reseco",
                    "Manguera EVAP agrietada",
                    "Válvula de purga o ventila EVAP con fuga"
                ),
                recommendedChecks = listOf(
                    "Revisar y apretar el tapón/cuello de llenado de combustible",
                    "Inspeccionar mangueras del canister EVAP"
                ),
                severity = DtcSeverity.INFO
            ),
            DtcInfo(
                code = "P0455",
                titleEs = "Fuga grande en sistema EVAP",
                descriptionEs = "Pérdida importante de vacío/presión en el circuito de vapores de combustible.",
                possibleCauses = listOf(
                    "Tapa de combustible abierta o sin sellar",
                    "Manguera desconectada del canister",
                    "Válvula de ventilación EVAP atascada abierta"
                ),
                recommendedChecks = listOf(
                    "Verificar sellado del tapón/boca sin tapa (capless GM)",
                    "Revisar conexiones del canister bajo el chasis"
                )
            ),
            DtcInfo(
                code = "P0128",
                titleEs = "Temperatura de refrigerante por debajo del termostato",
                descriptionEs = "El motor tarda demasiado en alcanzar su temperatura normal de operación.",
                possibleCauses = listOf(
                    "Termostato atascado abierto",
                    "Sensor de temperatura ECT con lectura baja"
                ),
                recommendedChecks = listOf(
                    "Monitorear temperatura de refrigerante en vivo tras 10 min de manejo"
                )
            ),
            DtcInfo(
                code = "P0562",
                titleEs = "Voltaje del sistema bajo",
                descriptionEs = "La computadora detectó voltaje por debajo del mínimo operativo.",
                possibleCauses = listOf(
                    "Batería descargada o en mal estado",
                    "Alternador no carga correctamente",
                    "Bornes flojos o masa/tierra sulfatada"
                ),
                recommendedChecks = listOf(
                    "Medir voltaje con motor apagado (~12.6V) y encendido (13.8V–14.5V)",
                    "Limpiar y apretar terminales de batería"
                ),
                severity = DtcSeverity.CRITICAL
            ),
            DtcInfo(
                code = "U0100",
                titleEs = "Pérdida de comunicación con ECM/PCM",
                descriptionEs = "Un módulo (como Transmisión o 4x4) perdió comunicación momentánea con la computadora de motor.",
                possibleCauses = listOf(
                    "Caída de voltaje de batería al arrancar",
                    "Conector CAN flojo o humedad en arnés",
                    "Interferencia o falla en bus CAN"
                ),
                recommendedChecks = listOf(
                    "Verificar estado de batería y conexiones a tierra",
                    "Borrar códigos y comprobar si regresa tras prueba de manejo"
                ),
                severity = DtcSeverity.CRITICAL
            ),
            DtcInfo(
                code = "U0121",
                titleEs = "Pérdida de comunicación con módulo ABS (EBCM)",
                descriptionEs = "Otros módulos no reciben mensajes del módulo de frenos ABS.",
                possibleCauses = listOf(
                    "Fusible de ABS quemado o falso contacto",
                    "Voltaje bajo de batería",
                    "Conector de módulo ABS sucio o dañado"
                ),
                recommendedChecks = listOf(
                    "Revisar fusibles del ABS en caja de motor",
                    "Inspeccionar conector del módulo ABS"
                ),
                severity = DtcSeverity.CRITICAL
            ),
            DtcInfo(
                code = "U0140",
                titleEs = "Pérdida de comunicación con BCM (Carrocería)",
                descriptionEs = "Falla de comunicación en red CAN con el módulo de carrocería.",
                possibleCauses = listOf(
                    "Batería baja o desconexión reciente",
                    "Conector del BCM flojo o humedad"
                ),
                recommendedChecks = listOf(
                    "Verificar voltaje de batería y fusibles del BCM"
                )
            ),
            DtcInfo(
                code = "C0035",
                titleEs = "Circuito de sensor de velocidad rueda delantera izquierda",
                descriptionEs = "El módulo ABS detecta señal ausente o errática en la rueda delantera izquierda.",
                possibleCauses = listOf(
                    "Cable de sensor ABS roto o rozado (común en uso 4x4)",
                    "Sensor sucio con lodo/metal o defectuoso",
                    "Rodamiento/maza con juego excesivo"
                ),
                recommendedChecks = listOf(
                    "Inspeccionar cableado del sensor detrás de la rueda delantera izquierda",
                    "Limpiar sensor y revisar conector"
                )
            ),
            DtcInfo(
                code = "B0012",
                titleEs = "Circuito de bolsa de aire frontal del conductor",
                descriptionEs = "Resistencia fuera de rango en el circuito del airbag del volante.",
                possibleCauses = listOf(
                    "Resorte de reloj (clockspring) dañado",
                    "Conector amarillo bajo columna o volante flojo"
                ),
                recommendedChecks = listOf(
                    "No manipular airbag sin desconectar batería y esperar 10 minutos",
                    "Revisar código exacto en taller autorizado"
                ),
                severity = DtcSeverity.CRITICAL
            )
        )
        builtIns.forEach { map[it.code] = it }
    }
}
