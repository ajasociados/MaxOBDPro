package com.maxobdpro.app.data

import com.maxobdpro.app.model.VehicleProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class VehicleSearchResult(
    val sourceName: String,
    val profile: VehicleProfile
)

object VehicleLookupRepository {

    fun builtInPresets(): List<VehicleProfile> = listOf(
        VehicleProfile("Chevrolet", "Colorado Z71 Extended 4x4 (USA)", "2016", "3.6L V6 LFX Gasolina (SIDI/VVT)", "1GCGTDE31G1366280"),
        VehicleProfile("Chevrolet", "Silverado 1500 4x4", "2018", "5.3L V8 EcoTec3 L83 Gasolina", "Pendiente de leer"),
        VehicleProfile("Toyota", "Tacoma TRD Off-Road 4x4", "2020", "3.5L V6 2GR-FKS Gasolina", "Pendiente de leer"),
        VehicleProfile("Toyota", "Hilux 4x4", "2019", "2.8L / 2.7L", "Pendiente de leer"),
        VehicleProfile("Ford", "F-150 XLT 4x4", "2019", "3.5L EcoBoost / 5.0L V8", "Pendiente de leer"),
        VehicleProfile("Ford", "Ranger XLT 4x4", "2021", "2.3L EcoBoost Gasolina", "Pendiente de leer"),
        VehicleProfile("Honda", "CR-V / Civic", "2018", "1.5L Turbo / 2.0L i-VTEC", "Pendiente de leer"),
        VehicleProfile("Hyundai", "Tucson / Santa Fe", "2020", "2.0L / 2.4L GDI Gasolina", "Pendiente de leer"),
        VehicleProfile("Kia", "Sportage / Sorento", "2021", "2.4L / 2.5L GDI Gasolina", "Pendiente de leer"),
        VehicleProfile("Nissan", "Frontier / NP300", "2020", "3.8L V6 / 2.5L Gasolina", "Pendiente de leer"),
        VehicleProfile("Jeep", "Wrangler / Grand Cherokee", "2018", "3.6L V6 Pentastar Gasolina", "Pendiente de leer")
    )

    /**
     * Source 1: Official US NHTSA vPIC VIN Decoder API.
     */
    suspend fun decodeVinNhtsa(vin: String): Result<VehicleSearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanVin = vin.trim().uppercase()
            require(cleanVin.length >= 11) { "El VIN debe tener al menos 11–17 caracteres." }
            val jsonStr = httpGet("https://vpic.nhtsa.dot.gov/api/vehicles/decodevinvalues/$cleanVin?format=json")
            val arr = JSONObject(jsonStr).getJSONArray("Results")
            val d = arr.getJSONObject(0)

            val make = d.optString("Make").trim().ifBlank { "Desconocida" }
            val model = d.optString("Model").trim().ifBlank { "Modelo" }
            val trim = d.optString("Trim").trim()
            val drive = d.optString("DriveType").trim()
            val year = d.optString("ModelYear").trim().ifBlank { "--" }
            val disp = d.optString("DisplacementL").trim()
            val cyl = d.optString("EngineCylinders").trim()
            val engModel = d.optString("EngineModel").trim()
            val fuel = d.optString("FuelTypePrimary").trim()

            val fullModel = listOf(model, trim, drive).filter { it.isNotBlank() }.joinToString(" ")
            val engineDesc = buildString {
                if (disp.isNotBlank()) append("${disp}L ")
                if (cyl.isNotBlank()) append("V/I$cyl ")
                if (engModel.isNotBlank()) append("$engModel ")
                if (fuel.isNotBlank()) append("($fuel)")
            }.trim().ifBlank { "Estándar OBD-II" }

            VehicleSearchResult(
                sourceName = "Fuente 1: NHTSA vPIC (EE.UU.)",
                profile = VehicleProfile(
                    make = make,
                    model = fullModel,
                    year = year,
                    engine = engineDesc,
                    vin = cleanVin
                )
            )
        }
    }

    /**
     * Source 2: NHTSA Models by Make & Year API.
     */
    suspend fun searchModelsNhtsa(make: String, year: String): Result<List<VehicleSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanMake = URLEncoder.encode(make.trim(), "UTF-8")
            val cleanYear = year.trim().filter { it.isDigit() }.ifBlank { "2020" }
            val jsonStr = httpGet("https://vpic.nhtsa.dot.gov/api/vehicles/GetModelsForMakeYear/make/$cleanMake/modelyear/$cleanYear?format=json")
            val arr = JSONObject(jsonStr).getJSONArray("Results")
            val list = mutableListOf<VehicleSearchResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val mk = obj.optString("Make_Name").trim()
                val md = obj.optString("Model_Name").trim()
                if (mk.isNotBlank() && md.isNotBlank()) {
                    list.add(
                        VehicleSearchResult(
                            sourceName = "Fuente 2: NHTSA Catálogo Marca/Año",
                            profile = VehicleProfile(
                                make = mk,
                                model = md,
                                year = cleanYear,
                                engine = "OBD-II / CAN Estándar",
                                vin = "Pendiente de leer"
                            )
                        )
                    )
                }
            }
            list.distinctBy { "${it.profile.make}_${it.profile.model}" }.take(40)
        }
    }

    /**
     * Source 3: CarQuery Public Vehicle Database API.
     */
    suspend fun searchModelsCarQuery(make: String, year: String): Result<List<VehicleSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanMake = URLEncoder.encode(make.trim().lowercase(), "UTF-8")
            val cleanYear = year.trim().filter { it.isDigit() }.ifBlank { "2020" }
            val raw = httpGet("https://www.carqueryapi.com/api/0.3/?cmd=getModels&make=$cleanMake&year=$cleanYear")
            val jsonStr = raw.trim().removePrefix("?(").removeSuffix(");").trim()
            val arr = JSONObject(jsonStr).getJSONArray("Models")
            val list = mutableListOf<VehicleSearchResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val md = obj.optString("model_name").trim()
                if (md.isNotBlank()) {
                    list.add(
                        VehicleSearchResult(
                            sourceName = "Fuente 3: CarQuery Internacional",
                            profile = VehicleProfile(
                                make = make.trim().replaceFirstChar { it.uppercase() },
                                model = md,
                                year = cleanYear,
                                engine = "OBD-II / Multi-Marca",
                                vin = "Pendiente de leer"
                            )
                        )
                    )
                }
            }
            list.distinctBy { it.profile.model }.take(40)
        }
    }

    /**
     * Source 4 (Offline): Local Multi-Make Catalog filter.
     */
    fun searchLocalCatalog(query: String): List<VehicleSearchResult> {
        val q = query.trim().lowercase()
        return builtInPresets()
            .filter {
                q.isBlank() ||
                    it.make.lowercase().contains(q) ||
                    it.model.lowercase().contains(q) ||
                    it.year.contains(q)
            }
            .map { VehicleSearchResult("Fuente Local (Sin Internet)", it) }
    }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 10000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "AutoDiagPro/1.0")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw IllegalStateException("HTTP $code")
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        return body
    }
}
