package de.alphaview.monitor.transport.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.mtp.MtpConstants
import android.mtp.MtpDevice
import android.mtp.MtpObjectInfo
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import androidx.core.content.ContextCompat
import de.alphaview.monitor.model.CameraSdMediaItem
import de.alphaview.monitor.model.CameraSdScanResult
import de.alphaview.monitor.model.LogTag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Nativer Android USB-MTP SD-Karten-Scanner & High-Speed HQ-Transfer für Sony ILCE-6600 (VID 0x054C):
 * - Liest im Kamera-USB-Modus „MTP“ die komplette SD-Karte (alle Fotos: JPG/ARW/HEIF & Videos: MP4/MOV).
 * - Liefert blitzschnelle Kamera-Vorschaubilder direkt per MtpDevice.getThumbnail(handle).
 * - Überträgt Originale (inkl. 24-MP-JPG, RAW .ARW & 4K-/60fps-MP4) mit voller USB-Geschwindigkeit
 *   speicherschonend direkt auf den Gerätespeicher (MtpDevice.importFile, 0 MB Java-RAM-Last).
 */
class SonyUsbMtpScanner(context: Context) {

    companion object {
        private const val ACTION_USB_MTP_PERMISSION = "de.alphaview.monitor.USB_MTP_PERMISSION"
        private const val MAX_SCAN_ITEMS = 400
    }

    private data class ScoredItem(
        val sortTimestamp: Long,
        val handle: Int,
        val media: CameraSdMediaItem,
    )

    private val appContext = context.applicationContext
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as UsbManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mtpMutex = Mutex()

    @Volatile
    private var mtpDevice: MtpDevice? = null
    @Volatile
    private var usbConn: UsbDeviceConnection? = null
    @Volatile
    private var openDeviceId: Int = -1

    fun findSonyUsbDevice(): UsbDevice? {
        val devices = runCatching { usbManager.deviceList.values }.getOrNull() ?: return null
        val sonyDevices = devices.filter { it.vendorId == SonyUsbTransport.SONY_VENDOR_ID }
        if (sonyDevices.isEmpty()) return null
        return sonyDevices.firstOrNull { dev ->
            (0 until dev.interfaceCount).any { idx ->
                dev.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE
            }
        } ?: sonyDevices.first()
    }

    suspend fun closeSession() {
        mtpMutex.withLock {
            closeSessionUnsafe()
        }
    }

    private fun closeSessionUnsafe() {
        runCatching { mtpDevice?.close() }
        runCatching { usbConn?.close() }
        mtpDevice = null
        usbConn = null
        openDeviceId = -1
    }

    suspend fun scanSdCard(
        onLog: (LogTag, String, Boolean) -> Unit,
    ): CameraSdScanResult = withContext(Dispatchers.IO) {
        val device = findSonyUsbDevice()
            ?: return@withContext CameraSdScanResult(
                items = emptyList(),
                supported = false,
                message = "Keine Sony-Kamera per USB angeschlossen.",
            )

        val productLabel = device.productName?.takeIf { it.isNotBlank() } ?: "ILCE-6600"
        val isMassStorageOnly = (0 until device.interfaceCount).all {
            device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE
        }
        if (isMassStorageOnly) {
            onLog(
                LogTag.USB,
                "USB-Massenspeicher erkannt – bitte für direkten Galerie-Import an der ILCE-6600 USB-Verbindung auf „MTP“ stellen.",
                false,
            )
            return@withContext CameraSdScanResult(
                items = emptyList(),
                supported = false,
                message = "Die ILCE-6600 steht auf USB-Massenspeicher. Bitte im Kamera-Menü → Einrichtung → USB-Verbindung → „MTP“ wählen und „SD auslesen“ tippen.",
            )
        }

        if (!usbManager.hasPermission(device)) {
            onLog(LogTag.USB, "Fordere USB-MTP-Berechtigung für $productLabel an…", false)
            val granted = requestPermissionAndAwait(device, timeoutMs = 25_000L)
            if (!granted) {
                return@withContext CameraSdScanResult(
                    items = emptyList(),
                    supported = false,
                    message = "USB-Berechtigung für $productLabel wurde nicht erteilt. Bitte erneut tippen und im Android-Dialog „OK“ wählen.",
                )
            }
        }

        val pidHex = String.format(Locale.US, "0x%04X", device.productId)
        mtpMutex.withLock {
            var mtp = ensureMtpOpenedUnsafe(device)
            if (mtp == null) {
                // Falls eine alte PTP-Sitzung oder ein Endpoint-STALL hing, sauber bereinigen & neu öffnen
                recoverStalePtpSessionUnsafe(device)
                delay(280L)
                mtp = ensureMtpOpenedUnsafe(device)
            }
            if (mtp == null) {
                onLog(
                    LogTag.USB,
                    "USB-MTP: MtpDevice.open() für $productLabel ($pidHex) fehlgeschlagen.",
                    true,
                )
                return@withLock CameraSdScanResult(
                    items = emptyList(),
                    supported = false,
                    message = "USB-MTP-Verbindung zu $productLabel ($pidHex) konnte nicht geöffnet werden (evtl. kurz Kabel ab- & anstecken).",
                )
            }

            // Sony ILCE-6600 benötigt im MTP-Modus oft 1–3 Sekunden („USB wird verbunden…“),
            // bis die SD-Karte vollständig eingehängt ist und GetStorageIDs befüllt wird!
            var storageIds: IntArray? = null
            for (attempt in 1..6) {
                val ids = runCatching { mtp?.storageIds }.getOrNull()
                if (ids != null && ids.isNotEmpty()) {
                    storageIds = ids
                    break
                }
                if (attempt == 3) {
                    // Nach ~1,2 s einmal komplett schließen, verwaiste PTP-Sitzung/STALL bereinigen & frisch öffnen
                    closeSessionUnsafe()
                    recoverStalePtpSessionUnsafe(device)
                    delay(300L)
                    mtp = ensureMtpOpenedUnsafe(device)
                    if (mtp == null) break
                } else {
                    delay(550L)
                }
            }

            val activeMtp = mtp
            val activeStorageIds = storageIds
            if (activeMtp == null || activeStorageIds == null || activeStorageIds.isEmpty()) {
                val devModel = runCatching { activeMtp?.deviceInfo?.model }.getOrNull()?.takeIf { it.isNotBlank() } ?: "?"
                val opsCount = runCatching { activeMtp?.deviceInfo?.operationsSupported?.size }.getOrNull() ?: 0
                closeSessionUnsafe()
                val looksLikeMtpPid = device.productId == 0x0D0F
                onLog(
                    LogTag.USB,
                    "USB-MTP: Keine SD-Speicher-IDs gemeldet ($productLabel $pidHex, model=$devModel, ops=$opsCount).",
                    true,
                )
                return@withLock CameraSdScanResult(
                    items = emptyList(),
                    supported = false,
                    message = if (looksLikeMtpPid) {
                        "Die ILCE-6600 ist zwar im MTP-Modus ($pidHex), hat die SD-Karte aber noch nicht freigegeben. Bitte warten bis die Kamera „USB-Modus MTP“ anzeigt, ggf. Kabel kurz neu einstecken und „SD auslesen“ tippen."
                    } else {
                        "Die ILCE-6600 ($pidHex) steckt noch im Live-Modus („PC-Fernbedienung“). Für Zugriff auf die gesamte SD-Karte bitte an der Kamera USB-Verbindung → „MTP“ wählen."
                    },
                )
            }

            val dateFmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY)
            val collected = ArrayList<ScoredItem>(128)

            for (storageId in activeStorageIds) {
                val handles = collectMediaHandlesUnsafe(activeMtp, storageId)
                // Rückwärts iterieren, da neue Aufnahmen bei Sony fast immer die höchsten Handles haben
                val reversed = handles.asReversed()
                for (handle in reversed) {
                    if (collected.size >= MAX_SCAN_ITEMS) break
                    val info = runCatching { activeMtp.getObjectInfo(handle) }.getOrNull() ?: continue
                    val item = mapMtpObjectInfo(handle, info, dateFmt) ?: continue
                    val ts = normalizeMtpTimestampMs(info.dateModified.takeIf { it > 0L } ?: info.dateCreated)
                    collected += ScoredItem(ts, handle, item)
                }
            }

            if (collected.isEmpty()) {
                return@withLock CameraSdScanResult(
                    items = emptyList(),
                    supported = true,
                    sourceLabel = "USB-MTP ($productLabel)",
                    message = "SD-Karte über USB-MTP verbunden, aber keine Fotos oder Videos gefunden.",
                )
            }

            collected.sortWith(
                compareByDescending<ScoredItem> { it.sortTimestamp }
                    .thenByDescending { it.handle }
            )
            val resultItems = collected.map { it.media }
            val photoCount = resultItems.count { it.kind != "movie" }
            val videoCount = resultItems.count { it.kind == "movie" }
            onLog(
                LogTag.USB,
                "USB-MTP SD-Karte gelesen: $photoCount Fotos & $videoCount Videos auf $productLabel bereit.",
                false,
            )

            CameraSdScanResult(
                items = resultItems,
                supported = true,
                sourceLabel = "USB-MTP · $photoCount Fotos · $videoCount Videos",
                message = "${resultItems.size} Dateien direkt per USB-Kabel bereit.",
            )
        }
    }

    suspend fun loadThumbnail(item: CameraSdMediaItem): ByteArray? = withContext(Dispatchers.IO) {
        if (item.sourceKind != "usb_mtp" || item.mtpObjectHandle == 0) return@withContext null
        mtpMutex.withLock {
            val mtp = mtpDevice ?: return@withLock null
            val thumb = runCatching { mtp.getThumbnail(item.mtpObjectHandle) }.getOrNull()
            if (thumb != null && thumb.size > 64) thumb else null
        }
    }

    suspend fun downloadToFile(
        item: CameraSdMediaItem,
        destFile: File,
        onProgress: (Int) -> Unit,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        if (item.sourceKind != "usb_mtp" || item.mtpObjectHandle == 0) return@withContext false
        val device = findSonyUsbDevice() ?: return@withContext false

        mtpMutex.withLock {
            val mtp = ensureMtpOpenedUnsafe(device) ?: return@withLock false
            val expectedBytes = item.sizeBytes.coerceAtLeast(1L)
            onProgress(1)

            // Fortschritts-Beobachter parallel zum nativen C++-MTP-Dateistream
            val watcher = scope.launch {
                var lastPct = 1
                while (isActive) {
                    delay(120L)
                    val written = runCatching { destFile.length() }.getOrDefault(0L)
                    if (written > 0L && expectedBytes > 0L) {
                        val pct = ((written * 100L) / expectedBytes).toInt().coerceIn(2, 98)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }

            val ok = try {
                mtp.importFile(item.mtpObjectHandle, destFile.absolutePath)
            } catch (e: Exception) {
                onLog(LogTag.USB, "USB-MTP Transfer-Fehler (${item.title}): ${e.message}", true)
                false
            } finally {
                watcher.cancel()
            }

            if (ok && destFile.exists() && destFile.length() > 0L) {
                onProgress(100)
                val mb = destFile.length() / (1024.0 * 1024.0)
                onLog(
                    LogTag.USB,
                    "USB-MTP HQ-Transfer fertig: ${item.title} (${String.format(Locale.GERMANY, "%.1f", mb)} MB).",
                    false,
                )
                true
            } else {
                runCatching { destFile.delete() }
                false
            }
        }
    }

    suspend fun downloadToBytes(
        item: CameraSdMediaItem,
        onProgress: (Int) -> Unit,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val tmp = File(appContext.cacheDir, "mtp_tmp_${System.nanoTime()}.${item.fileExt.lowercase(Locale.US)}")
        try {
            val ok = downloadToFile(item, tmp, onProgress, onLog)
            if (!ok || !tmp.exists()) null else tmp.readBytes()
        } finally {
            runCatching { tmp.delete() }
        }
    }

    private fun ensureMtpOpenedUnsafe(device: UsbDevice): MtpDevice? {
        val existing = mtpDevice
        if (existing != null && openDeviceId == device.deviceId) {
            return existing
        }
        closeSessionUnsafe()
        val conn = runCatching { usbManager.openDevice(device) }.getOrNull() ?: return null
        val mtp = MtpDevice(device)
        val opened = runCatching { mtp.open(conn) }.getOrDefault(false)
        if (!opened) {
            runCatching { mtp.close() }
            runCatching { conn.close() }
            return null
        }
        usbConn = conn
        mtpDevice = mtp
        openDeviceId = device.deviceId
        return mtp
    }

    /**
     * Bereinigt hängende Bulk-Endpunkte (STALL) und schließt eine ggf. noch offene PTP-Sitzung (0x1003),
     * damit Androids MtpDevice anschließend sauber eine frische MTP-Sitzung öffnen kann.
     */
    private fun recoverStalePtpSessionUnsafe(device: UsbDevice) {
        val conn = runCatching { usbManager.openDevice(device) }.getOrNull() ?: return
        var claimedIntf: UsbInterface? = null
        try {
            var bulkIn: UsbEndpoint? = null
            var bulkOut: UsbEndpoint? = null
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_STILL_IMAGE) {
                    for (e in 0 until intf.endpointCount) {
                        val ep = intf.getEndpoint(e)
                        if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                            if (ep.direction == UsbConstants.USB_DIR_IN && bulkIn == null) bulkIn = ep
                            if (ep.direction == UsbConstants.USB_DIR_OUT && bulkOut == null) bulkOut = ep
                        }
                    }
                    if (bulkIn != null && bulkOut != null) {
                        claimedIntf = intf
                        break
                    }
                }
            }
            val intf = claimedIntf ?: return
            if (!conn.claimInterface(intf, true)) {
                claimedIntf = null
                return
            }
            // CLEAR_FEATURE(ENDPOINT_HALT) für beide Bulk-Endpunkte
            bulkIn?.let { runCatching { conn.controlTransfer(0x02, 0x01, 0, it.address, null, 0, 350) } }
            bulkOut?.let { runCatching { conn.controlTransfer(0x02, 0x01, 0, it.address, null, 0, 350) } }
            // Still Image Class Reset
            runCatching { conn.controlTransfer(0x21, 0x66, 0, intf.id, null, 0, 400) }
            // Einmalig PTP CloseSession (0x1003) senden, falls eine Vor-Sitzung offen war
            val closePkt = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(12)
                putShort(0x0001) // Command
                putShort(0x1003) // CloseSession
                putInt(1)
            }.array()
            bulkOut?.let { runCatching { conn.bulkTransfer(it, closePkt, closePkt.size, 400) } }
            val drain = ByteArray(512)
            bulkIn?.let { epIn ->
                repeat(2) {
                    val n = runCatching { conn.bulkTransfer(epIn, drain, drain.size, 120) }.getOrDefault(-1)
                    if (n <= 0) return@repeat
                }
            }
        } finally {
            claimedIntf?.let { runCatching { conn.releaseInterface(it) } }
            runCatching { conn.close() }
        }
    }

    private fun collectMediaHandlesUnsafe(mtp: MtpDevice, storageId: Int): List<Int> {
        // 1. Schnellpfad: Flache Abfrage (parent = 0) – prüfen, ob wirklich Mediendateien (nicht nur Ordner!) enthalten sind
        val flat = runCatching { mtp.getObjectHandles(storageId, 0, 0) }.getOrNull()
        if (flat != null && flat.isNotEmpty()) {
            val sampleStep = (flat.size / 16).coerceAtLeast(1)
            var hasNonFolder = false
            var idx = 0
            while (idx < flat.size) {
                val info = runCatching { mtp.getObjectInfo(flat[idx]) }.getOrNull()
                if (info != null && info.format != MtpConstants.FORMAT_ASSOCIATION) {
                    hasNonFolder = true
                    break
                }
                idx += sampleStep
            }
            if (hasNonFolder) {
                return flat.toList()
            }
        }

        // 2. Zuverlässiger BFS-Ordner-Walk ab Root (-1 = 0xFFFFFFFF) durch DCIM / 100MSDCF / PRIVATE / M4ROOT / CLIP / MP_ROOT
        val result = ArrayList<Int>(160)
        val queue = ArrayDeque<Int>()
        queue.add(-1) // 0xFFFFFFFF = Root
        if (flat != null) {
            for (h in flat) queue.addLast(h)
        }
        val visited = HashSet<Int>()
        while (queue.isNotEmpty() && result.size < MAX_SCAN_ITEMS * 3) {
            val parent = queue.removeFirst()
            if (!visited.add(parent)) continue
            val children = runCatching { mtp.getObjectHandles(storageId, 0, parent) }.getOrNull() ?: continue
            for (h in children) {
                val info = runCatching { mtp.getObjectInfo(h) }.getOrNull() ?: continue
                if (info.format == MtpConstants.FORMAT_ASSOCIATION) {
                    queue.addLast(h)
                } else {
                    result += h
                }
            }
        }
        return result
    }

    private fun mapMtpObjectInfo(
        handle: Int,
        info: MtpObjectInfo,
        dateFmt: SimpleDateFormat,
    ): CameraSdMediaItem? {
        if (info.format == MtpConstants.FORMAT_ASSOCIATION) return null
        val name = info.name?.trim().orEmpty()
        if (name.isBlank()) return null
        val upper = name.uppercase(Locale.US)
        // Sony Sidecar-/Index-Dateien ignorieren
        if (upper.endsWith(".XML") || upper.endsWith(".THM") || upper.endsWith(".IND") || upper.endsWith(".DAT") || upper.endsWith(".BIN")) {
            return null
        }

        val isMovie = info.format == MtpConstants.FORMAT_MP4_CONTAINER ||
            info.format == MtpConstants.FORMAT_MPEG ||
            info.format == MtpConstants.FORMAT_3GP_CONTAINER ||
            upper.endsWith(".MP4") ||
            upper.endsWith(".MOV")

        val isRaw = upper.endsWith(".ARW") || upper.endsWith(".DNG")
        val isPhoto = !isMovie && (
            info.format == MtpConstants.FORMAT_EXIF_JPEG ||
                info.format == MtpConstants.FORMAT_JFIF ||
                info.format == MtpConstants.FORMAT_PNG ||
                upper.endsWith(".JPG") ||
                upper.endsWith(".JPEG") ||
                upper.endsWith(".HIF") ||
                upper.endsWith(".HEIF") ||
                isRaw
            )

        if (!isMovie && !isPhoto) return null

        val sizeBytes = info.compressedSizeLong.coerceAtLeast(0L)
        if (sizeBytes < 4096L) return null // Winzige System-Artefakte überspringen

        val ext = name.substringAfterLast('.', if (isMovie) "MP4" else "JPG").uppercase(Locale.US)
        val w = info.imagePixWidth
        val h = info.imagePixHeight
        val sizeStr = formatSizeHint(sizeBytes)
        val resHint = buildString {
            when {
                isRaw -> append("Sony RAW (.ARW)")
                isMovie && (w >= 3800 || h >= 2100) -> append("4K Video")
                isMovie && (w >= 1900 || h >= 1000) -> append("Full HD Video")
                isMovie -> append("Original-Video")
                w > 0 && h > 0 -> {
                    val mp = ((w.toLong() * h.toLong()) / 1_000_000.0)
                    if (mp >= 1.0) append(String.format(Locale.GERMANY, "%.0f MP", mp))
                    else append("${w}×${h}")
                }
                else -> append("Original-Foto")
            }
            if (sizeStr.isNotBlank()) append(" · $sizeStr")
        }

        val ts = normalizeMtpTimestampMs(info.dateModified.takeIf { it > 0L } ?: info.dateCreated)
        val dateText = if (ts > 0L) dateFmt.format(Date(ts)) else ""

        return CameraSdMediaItem(
            uri = "mtp://$handle/$name",
            title = name,
            kind = if (isMovie) "movie" else "still",
            createdTime = dateText,
            downloadUrl = "mtp://$handle",
            thumbnailUrl = null,
            fileExt = ext,
            resolutionHint = resHint,
            sizeBytes = sizeBytes,
            sourceKind = "usb_mtp",
            mtpObjectHandle = handle,
        )
    }

    private fun normalizeMtpTimestampMs(raw: Long): Long = when {
        raw <= 0L -> 0L
        raw < 10_000_000_000L -> raw * 1000L // Sekunden -> Millisekunden absichern
        else -> raw
    }

    private fun formatSizeHint(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) {
            String.format(Locale.GERMANY, "%.1f MB", mb)
        } else {
            "${(bytes / 1024L).coerceAtLeast(1L)} KB"
        }
    }

    private suspend fun requestPermissionAndAwait(device: UsbDevice, timeoutMs: Long): Boolean {
        if (usbManager.hasPermission(device)) return true
        val deferred = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != ACTION_USB_MTP_PERMISSION) return
                val extraDevice: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }
                if (extraDevice != null && extraDevice.deviceId != device.deviceId) return
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) ||
                    usbManager.hasPermission(device)
                deferred.complete(granted)
            }
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            IntentFilter(ACTION_USB_MTP_PERMISSION),
            ContextCompat.RECEIVER_EXPORTED,
        )
        try {
            val intent = Intent(ACTION_USB_MTP_PERMISSION).apply {
                setPackage(appContext.packageName)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(appContext, device.deviceId + 1000, intent, flags)
            usbManager.requestPermission(device, pendingIntent)

            val pollFallback = scope.launch {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (isActive && !deferred.isCompleted && System.currentTimeMillis() < deadline) {
                    delay(300L)
                    if (usbManager.hasPermission(device)) {
                        deferred.complete(true)
                        break
                    }
                    val stillPresent = runCatching {
                        usbManager.deviceList.values.any { it.deviceId == device.deviceId }
                    }.getOrDefault(false)
                    if (!stillPresent) {
                        deferred.complete(false)
                        break
                    }
                }
            }
            val res = withTimeoutOrNull(timeoutMs) { deferred.await() } ?: usbManager.hasPermission(device)
            pollFallback.cancel()
            return res
        } finally {
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }
}
