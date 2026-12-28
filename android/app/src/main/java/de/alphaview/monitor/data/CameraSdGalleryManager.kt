package de.alphaview.monitor.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import de.alphaview.monitor.model.CameraSdMediaItem
import de.alphaview.monitor.model.CameraSdScanResult
import de.alphaview.monitor.model.LogTag
import de.alphaview.monitor.transport.usb.SonyUsbMtpScanner
import de.alphaview.monitor.transport.usb.SonyUsbTransport
import de.alphaview.monitor.transport.wifi.SonyDlnaGalleryClient
import de.alphaview.monitor.transport.wifi.SonyWifiTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Einheitlicher Manager für den Zugriff auf die GESAMTE Sony ILCE-6600 SD-Karte:
 * 1. USB-Kabel im Modus „MTP“ (natives Android MtpDevice – extrem schnell, inkl. JPG, RAW .ARW & 4K/60fps MP4).
 * 2. WLAN im Modus „An Smartphone senden → Auf Smartphone auswählen“ (UPnP/DLNA ContentDirectory, wie Imaging Edge).
 * 3. Fallback auf ScalarWebAPI /sony/avContent (falls im aktuellen WLAN-Modus aktiv).
 * Hält zudem einen speicherschonenden 80-Thumbnail-LruCache für flüssiges Scrollen bei 60 fps.
 */
class CameraSdGalleryManager(
    context: Context,
    private val usbTransport: SonyUsbTransport,
    private val wifiTransport: SonyWifiTransport,
) {
    private val mtpScanner = SonyUsbMtpScanner(context)
    private val dlnaClient = SonyDlnaGalleryClient(context)

    private val thumbCache = object : LruCache<String, Bitmap>(80) {}

    suspend fun closeUsbMtpSession() {
        mtpScanner.closeSession()
    }

    suspend fun scanFullSdCard(
        wifiSsid: String,
        wifiPassword: String,
        cameraIp: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): CameraSdScanResult = withContext(Dispatchers.IO) {
        var usbHint: String? = null

        // 1. Prüfen, ob eine Sony-Kamera per USB-Kabel steckt
        if (mtpScanner.findSonyUsbDevice() != null) {
            if (usbTransport.state.value.connected) {
                // Aktiver USB Live-Monitor (PC-Fernbedienung) bleibt unberührt!
                usbHint = "USB steckt im Live-Modus („PC-Fernbedienung“). Für die komplette SD-Karte per Kabel kurz auf USB-Verbindung → „MTP“ umstellen."
                onLog(LogTag.USB, usbHint, false)
            } else {
                val mtpRes = mtpScanner.scanSdCard(onLog)
                if (mtpRes.supported) {
                    return@withContext mtpRes
                }
                usbHint = mtpRes.message
            }
        }

        // 2. WLAN „An Smartphone senden → Auf Smartphone auswählen“ (UPnP/DLNA Medienserver)
        val dlnaRes = dlnaClient.scanSdCard(
            ssid = wifiSsid,
            password = wifiPassword,
            cameraIp = cameraIp,
            onLog = onLog,
        )
        if (dlnaRes.supported) {
            return@withContext dlnaRes
        }

        // 3. Fallback: Falls Sony WLAN-Steuerung verbunden ist, avContent prüfen
        if (wifiTransport.state.value.connected) {
            val avRes = wifiTransport.listCameraSdMedia()
            if (avRes.supported) {
                return@withContext avRes.copy(
                    sourceLabel = "WLAN (avContent · ${avRes.items.size} Dateien)",
                )
            }
        }

        val combinedHint = buildString {
            if (!usbHint.isNullOrBlank()) {
                append(usbHint)
                append("\n\n")
            }
            append("So greifst du auf deine gesamte ILCE-6600 SD-Karte zu:\n")
            append("• Per USB-Kabel (am schnellsten): Kamera-Menü → Einrichtung → USB-Verbindung → „MTP“ wählen und „SD auslesen“ tippen.\n")
            append("• Per WLAN (wie Imaging Edge): An der Kamera „An Smartphone senden“ → „Auf Smartphone auswählen“ starten und „SD auslesen“ tippen.")
        }

        CameraSdScanResult(
            items = emptyList(),
            supported = false,
            message = combinedHint,
        )
    }

    suspend fun loadThumbnailBitmap(item: CameraSdMediaItem): Bitmap? = withContext(Dispatchers.IO) {
        thumbCache.get(item.uri)?.takeIf { !it.isRecycled }?.let { return@withContext it }

        val bytes = when (item.sourceKind) {
            "usb_mtp" -> mtpScanner.loadThumbnail(item)
            "wifi_dlna" -> dlnaClient.loadThumbnail(item)
            else -> dlnaClient.loadThumbnail(item)
        } ?: return@withContext null

        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }.getOrNull()
        if (bmp != null) {
            thumbCache.put(item.uri, bmp)
        }
        bmp
    }

    suspend fun downloadToFile(
        item: CameraSdMediaItem,
        destFile: File,
        onProgress: (Int) -> Unit,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Boolean = when (item.sourceKind) {
        "usb_mtp" -> mtpScanner.downloadToFile(item, destFile, onProgress, onLog)
        "wifi_dlna" -> dlnaClient.downloadToFile(item, destFile, onProgress, onLog)
        else -> wifiTransport.downloadCameraSdMediaToFile(item, destFile, onProgress)
    }

    suspend fun downloadToBytes(
        item: CameraSdMediaItem,
        onProgress: (Int) -> Unit,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): ByteArray? = when (item.sourceKind) {
        "usb_mtp" -> mtpScanner.downloadToBytes(item, onProgress, onLog)
        "wifi_dlna" -> dlnaClient.downloadToBytes(item, onProgress, onLog)
        else -> wifiTransport.downloadCameraSdMedia(item, onProgress)
    }
}
