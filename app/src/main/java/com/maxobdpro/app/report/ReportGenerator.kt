package com.maxobdpro.app.report

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.maxobdpro.app.model.DiagnosticReport
import com.maxobdpro.app.model.ModuleStatus
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReportGenerator {

    fun buildRepairPromptText(report: DiagnosticReport): String {
        val sb = StringBuilder()
        sb.appendLine("# REPORTE DE DIAGNÓSTICO AUTOMOTRIZ — AutoDiag Pro")
        sb.appendLine("Fecha: ${report.generatedAt}")
        sb.appendLine("Vehículo: ${report.vehicle.year} ${report.vehicle.make} ${report.vehicle.model}")
        sb.appendLine("Motor: ${report.vehicle.engine}")
        sb.appendLine("VIN: ${report.vehicle.vin}")
        sb.appendLine("Adaptador: ${report.adapterName}")
        sb.appendLine("Protocolo: ${report.vehicle.protocol} | Voltaje: ${report.vehicle.batteryVoltage}")
        sb.appendLine("Luz Check Engine (MIL): ${if (report.readiness.milOn) "ENCENDIDA" else "APAGADA"} | Monitores listos: ${report.readiness.monitorsReady}, Incompletos: ${report.readiness.monitorsIncomplete}")
        sb.appendLine()
        sb.appendLine("## ESTADO POR MÓDULO / COMPUTADORA")
        for (mod in report.modules) {
            val statusTxt = when (mod.status) {
                ModuleStatus.OK -> "OK (Sin fallas)"
                ModuleStatus.FAULT -> "CON FALLAS (${mod.dtcs.size})"
                ModuleStatus.PROTECTED_GATEWAY -> "PROTEGIDO (Gateway GM Global B)"
                ModuleStatus.NO_RESPONSE -> "SIN RESPUESTA"
                ModuleStatus.NOT_SCANNED -> "NO ESCANEADO"
            }
            sb.appendLine("- **${mod.nameEs} [${mod.txHeader}]**: $statusTxt ${if (mod.rawNote.isNotBlank()) "— ${mod.rawNote}" else ""}")
            for (dtc in mod.dtcs) {
                sb.appendLine("  - **${dtc.code}** (${dtc.state.labelEs}): ${dtc.info.titleEs}")
                sb.appendLine("    - Descripción: ${dtc.info.descriptionEs}")
                sb.appendLine("    - Posibles causas: ${dtc.info.possibleCauses.joinToString("; ")}")
            }
        }

        if (report.freezeFrame != null) {
            val ff = report.freezeFrame
            sb.appendLine()
            sb.appendLine("## FREEZE FRAME (Datos al momento de la falla ${ff.dtcCode})")
            sb.appendLine("- RPM: ${ff.rpm} | Velocidad: ${ff.speedKmh} | Temp. Refrigerante: ${ff.coolantTempC}")
            sb.appendLine("- Carga Motor: ${ff.engineLoadPct} | MAP/Turbo: ${ff.mapKpa} | STFT: ${ff.shortFuelTrimPct} | LTFT: ${ff.longFuelTrimPct}")
        }

        if (report.liveSnapshot.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("## SENSORES EN VIVO")
            for (pid in report.liveSnapshot) {
                val alert = if (pid.isAlertTriggered) " [ALERTA]" else ""
                sb.appendLine("- ${pid.nameEs}: ${pid.formattedValue}$alert")
            }
        }

        sb.appendLine()
        sb.appendLine("---")
        sb.appendLine("Por favor ayúdame a interpretar este reporte, identificar la causa más probable y darme pasos concretos de revisión y reparación.")
        return sb.toString()
    }

    fun listSavedPdfs(context: Context): List<File> {
        val dir = File(context.filesDir, "reports")
        if (!dir.exists()) return emptyList()
        return dir.listFiles { f -> f.isFile && f.extension.equals("pdf", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun savePdfToDownloads(context: Context, pdfFile: File): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, pdfFile.name)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AutoDiagPro")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    pdfFile.inputStream().use { inp -> inp.copyTo(out) }
                }
                return "Descargas/AutoDiagPro/${pdfFile.name}"
            }
        }
        val dlDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "AutoDiagPro").apply { mkdirs() }
        val dest = File(dlDir, pdfFile.name)
        pdfFile.copyTo(dest, overwrite = true)
        return "Downloads/AutoDiagPro/${pdfFile.name}"
    }

    fun exportPdf(context: Context, report: DiagnosticReport): File {
        val dir = File(context.filesDir, "reports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val safeModel = report.vehicle.model.replace(Regex("[^A-Za-z0-9_-]"), "_").take(22)
        val file = File(dir, "AutoDiag_${report.vehicle.year}_${safeModel}_$stamp.pdf")

        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        var pageNum = 1
        var pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
        var page = doc.startPage(pageInfo)
        var canvas = page.canvas
        var y = 46f

        val titlePaint = Paint().apply {
            color = Color.rgb(0, 120, 175)
            textSize = 18f
            isFakeBoldText = true
        }
        val headerPaint = Paint().apply {
            color = Color.rgb(30, 35, 45)
            textSize = 13f
            isFakeBoldText = true
        }
        val bodyPaint = Paint().apply {
            color = Color.rgb(40, 40, 40)
            textSize = 10.5f
        }
        val faultPaint = Paint().apply {
            color = Color.rgb(190, 35, 35)
            textSize = 10.5f
            isFakeBoldText = true
        }
        val okPaint = Paint().apply {
            color = Color.rgb(25, 135, 65)
            textSize = 10.5f
            isFakeBoldText = true
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - 40f) {
                doc.finishPage(page)
                pageNum++
                pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
                page = doc.startPage(pageInfo)
                canvas = page.canvas
                y = 46f
            }
        }

        fun drawWrapped(text: String, x: Float, paint: Paint, maxWidth: Float = 515f) {
            val words = text.split(" ")
            var line = ""
            for (w in words) {
                val test = if (line.isEmpty()) w else "$line $w"
                if (paint.measureText(test) > maxWidth) {
                    ensureSpace(15f)
                    canvas.drawText(line, x, y, paint)
                    y += 14f
                    line = w
                } else {
                    line = test
                }
            }
            if (line.isNotEmpty()) {
                ensureSpace(15f)
                canvas.drawText(line, x, y, paint)
                y += 14f
            }
        }

        canvas.drawText("AutoDiag Pro — Reporte Profesional de Diagnóstico", 40f, y, titlePaint)
        y += 22f
        drawWrapped("Fecha: ${report.generatedAt}", 40f, bodyPaint)
        drawWrapped("Vehículo: ${report.vehicle.year} ${report.vehicle.make} ${report.vehicle.model} (${report.vehicle.engine})", 40f, bodyPaint)
        drawWrapped("VIN: ${report.vehicle.vin}  |  Voltaje: ${report.vehicle.batteryVoltage}  |  Protocolo: ${report.vehicle.protocol}", 40f, bodyPaint)
        drawWrapped("MIL (Check Engine): ${if (report.readiness.milOn) "ENCENDIDA" else "APAGADA"}  |  Adaptador: ${report.adapterName}", 40f, bodyPaint)
        y += 10f

        ensureSpace(24f)
        canvas.drawText("1. Estado por Módulo / Computadora", 40f, y, headerPaint)
        y += 18f

        for (mod in report.modules) {
            ensureSpace(20f)
            val paint = when (mod.status) {
                ModuleStatus.FAULT -> faultPaint
                ModuleStatus.OK -> okPaint
                else -> bodyPaint
            }
            val label = when (mod.status) {
                ModuleStatus.OK -> "OK"
                ModuleStatus.FAULT -> "FALLA (${mod.dtcs.size})"
                ModuleStatus.PROTECTED_GATEWAY -> "PROTEGIDO (Gateway)"
                ModuleStatus.NO_RESPONSE -> "SIN RESPUESTA"
                ModuleStatus.NOT_SCANNED -> "NO ESCANEADO"
            }
            drawWrapped("• ${mod.nameEs} [${mod.txHeader}]: $label", 44f, paint)
            for (dtc in mod.dtcs) {
                drawWrapped("   - ${dtc.code} (${dtc.state.labelEs}): ${dtc.info.titleEs}", 54f, faultPaint)
                drawWrapped("     Causas: ${dtc.info.possibleCauses.joinToString(", ")}", 58f, bodyPaint)
            }
        }

        if (report.freezeFrame != null) {
            y += 10f
            ensureSpace(24f)
            canvas.drawText("2. Freeze Frame (${report.freezeFrame.dtcCode})", 40f, y, headerPaint)
            y += 18f
            val ff = report.freezeFrame
            drawWrapped("RPM: ${ff.rpm} | Velocidad: ${ff.speedKmh} | Refrigerante: ${ff.coolantTempC} | Carga: ${ff.engineLoadPct}", 44f, bodyPaint)
            drawWrapped("MAP/Turbo: ${ff.mapKpa} | STFT: ${ff.shortFuelTrimPct} | LTFT: ${ff.longFuelTrimPct}", 44f, bodyPaint)
        }

        if (report.liveSnapshot.isNotEmpty()) {
            y += 10f
            ensureSpace(24f)
            canvas.drawText("3. Captura de Sensores en Vivo", 40f, y, headerPaint)
            y += 18f
            for (pid in report.liveSnapshot) {
                drawWrapped("• ${pid.nameEs}: ${pid.formattedValue}", 44f, bodyPaint)
            }
        }

        doc.finishPage(page)
        FileOutputStream(file).use { out -> doc.writeTo(out) }
        doc.close()
        return file
    }
}
