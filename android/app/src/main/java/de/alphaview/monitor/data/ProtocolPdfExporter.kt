package de.alphaview.monitor.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.DiagnosticLog
import de.alphaview.monitor.model.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PdfExportResult(
    val filename: String,
    val savedToDownloads: Boolean,
    val shareIntent: Intent?,
)

/**
 * Erzeugt ein mehrseitiges A4-Diagnose-Protokoll als echtes PDF direkt auf dem Pixel 7a,
 * speichert es in Downloads/ und liefert einen FileProvider Share-Intent (z. B. für WhatsApp / E-Mail).
 */
class ProtocolPdfExporter(private val context: Context) {

    suspend fun exportAndBuildShareIntent(
        cameraState: CameraState,
        settings: UserSettings,
        logs: List<DiagnosticLog>,
    ): PdfExportResult = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())
        val humanTime = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.GERMANY).format(Date())
        val filename = "AlphaView_Protokoll_$stamp.pdf"

        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val marginX = 36f
        val maxLineChars = 84

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(63, 90, 74)
            textSize = 16f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(20, 25, 22)
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 35, 32)
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
        }
        val errorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(198, 40, 40)
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(90, 100, 94)
            textSize = 9f
            typeface = Typeface.SANS_SERIF
        }

        data class LineSpec(val text: String, val paint: Paint, val stepY: Float, val gapBefore: Float = 0f)

        val rows = mutableListOf<LineSpec>()
        rows += LineSpec("AlphaView Nativ (Android APK) - Diagnose-Protokoll", titlePaint, 22f)
        rows += LineSpec("Erstellt am: $humanTime | Geraet: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})", mutedPaint, 16f)

        rows += LineSpec("1. Kamera- & Verbindungsstatus", headingPaint, 16f, gapBefore = 8f)
        rows += LineSpec("Aktiver Transport: ${cameraState.activeTransport.name} | Verbunden: ${if (cameraState.connected) "JA" else "NEIN"}", bodyPaint, 13f)
        rows += LineSpec("Status: ${cameraState.statusText} | FPS: ${cameraState.fps}", bodyPaint, 13f)
        rows += LineSpec("Modus: ${settings.transportMode.label} | Kamera: ${settings.cameraDeviceName}", bodyPaint, 13f)
        rows += LineSpec("Gespeicherte SSID: ${settings.wifiSsid} | IP: ${settings.cameraIp}", bodyPaint, 13f)
        rows += LineSpec(
            "Belichtung: ${cameraState.exposureMode.code} | ${cameraState.shutterSpeed} | F${cameraState.fNumber} | ISO ${cameraState.iso} | EV ${cameraState.ev}",
            bodyPaint,
            13f,
        )
        rows += LineSpec(
            "Helfer: Peaking=${if (settings.peakingEnabled) "AN (${settings.peakingColor.label}/${settings.peakingSensitivity.label})" else "AUS"} | Zebra=${if (settings.zebraEnabled) "${settings.zebraLevel.percent}%" else "AUS"}",
            bodyPaint,
            13f,
        )

        rows += LineSpec("2. Verbindungsprotokoll (${logs.size} Eintraege)", headingPaint, 16f, gapBefore = 10f)
        if (logs.isEmpty()) {
            rows += LineSpec("Noch keine Protokolleintraege vorhanden.", mutedPaint, 14f)
        } else {
            logs.forEach { entry ->
                val full = "${entry.time} [${entry.tag.name}] ${entry.message}"
                val paint = if (entry.isError) errorPaint else bodyPaint
                wrapText(full, maxLineChars).forEachIndexed { idx, part ->
                    rows += LineSpec(if (idx == 0) part else "    $part", paint, 13f)
                }
            }
        }

        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var y = 46f

        for (row in rows) {
            if (y + row.gapBefore + row.stepY > pageHeight - 40f) {
                pdf.finishPage(page)
                pageNum++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                y = 46f
            }
            y += row.gapBefore
            page.canvas.drawText(row.text, marginX, y, row.paint)
            y += row.stepY
        }
        pdf.finishPage(page)

        val cacheDir = File(context.cacheDir, "alphaview_hq").apply { mkdirs() }
        val cachePdf = File(cacheDir, filename)
        FileOutputStream(cachePdf).use { fos -> pdf.writeTo(fos) }
        pdf.close()

        val saved = saveToDownloadsMediaStore(cachePdf, filename)

        val shareIntent = runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                cachePdf,
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "AlphaView Diagnose-Protokoll ($stamp)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.getOrNull()

        PdfExportResult(filename = filename, savedToDownloads = saved, shareIntent = shareIntent)
    }

    private fun saveToDownloadsMediaStore(sourceFile: File, filename: String): Boolean {
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AlphaView")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return false
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        }.getOrDefault(false)
    }

    private fun wrapText(text: String, maxChars: Int): List<String> {
        val clean = text.replace("\n", " ").trim()
        if (clean.length <= maxChars) return listOf(clean)
        val out = mutableListOf<String>()
        var remaining = clean
        while (remaining.length > maxChars) {
            val cut = remaining.lastIndexOf(' ', maxChars).let { if (it > 12) it else maxChars }
            out += remaining.substring(0, cut).trim()
            remaining = remaining.substring(cut).trim()
        }
        if (remaining.isNotEmpty()) out += remaining
        return out
    }
}
