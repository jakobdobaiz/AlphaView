package de.alphaview.monitor.transport.wifi

import android.content.Context
import android.util.Xml
import de.alphaview.monitor.model.CameraSdMediaItem
import de.alphaview.monitor.model.CameraSdScanResult
import de.alphaview.monitor.model.LogTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.URI
import java.util.Locale

/**
 * Sony ILCE-6600 WLAN „An Smartphone senden → Auf Smartphone auswählen“ (UPnP / DLNA ContentDirectory):
 * - Erkennt den Sony Medienserver automatisch per SSDP M-SEARCH oder Direkt-Check (DmsDesc.xml / dd.xml)
 *   sowohl auf 192.168.122.1 als auch auf 10.0.0.1 bzw. dem erkannten WLAN-Gateway.
 * - Durchsucht alle Datums-/Medienordner per SOAP ContentDirectory:1#Browse (DIDL-Lite XML).
 * - Trennt sauber zwischen schnellen JPEG_TN Vorschaubildern und vollen 24-MP-/4K-Original-URLs.
 * - Lädt Thumbnails und Originaldateien gebunden über das Kamera-WLAN (kein LTE-Routing-Konflikt!).
 */
class SonyDlnaGalleryClient(context: Context) {

    companion object {
        private const val CONTENT_DIR_SERVICE = "urn:schemas-upnp-org:service:ContentDirectory:1"
        private const val MAX_DLNA_ITEMS = 300
        private val XML_MEDIA_TYPE = "text/xml; charset=utf-8".toMediaType()
    }

    private data class ResCandidate(
        val url: String,
        val protocolInfo: String,
        val sizeBytes: Long,
        val resolution: String,
    )

    private data class BrowsePage(
        val containers: List<String>,
        val items: List<CameraSdMediaItem>,
    )

    private val wifiBinder = WifiNetworkBinder(context)

    @Volatile
    private var probeClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null, 1L, 2L, 2L)
    @Volatile
    private var boundClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null, 3L, 8L, 5L)
    @Volatile
    private var downloadClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null, 5L, 120L, 15L)

    suspend fun scanSdCard(
        ssid: String,
        password: String,
        cameraIp: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): CameraSdScanResult = withContext(Dispatchers.IO) {
        // 1. Kamera-WLAN sicher binden (nutzt bestehendes Kamera-WLAN sofort oder verbindet per Specifier)
        val existingNet = wifiBinder.ensureProcessBound()
        val net = existingNet ?: wifiBinder.bindToCameraWifi(
            ssid = ssid.ifBlank { "DIRECT-kxE1:ILCE-6600" },
            passphrase = password,
            timeoutMs = 12_000L,
        ).network

        if (net == null) {
            return@withContext CameraSdScanResult(
                items = emptyList(),
                supported = false,
                message = "Kein Kamera-WLAN verbunden.",
            )
        }

        probeClient = wifiBinder.createBoundOkHttpClient(net, 1L, 2L, 2L)
        boundClient = wifiBinder.createBoundOkHttpClient(net, 2L, 6L, 4L)
        downloadClient = wifiBinder.createBoundOkHttpClient(net, 5L, 120L, 15L)

        val candidateIps = buildList {
            wifiBinder.detectGatewayIp(net)?.takeIf { it.isNotBlank() }?.let { add(it) }
            cameraIp.trim().takeIf { it.isNotBlank() }?.let { add(it) }
            add("192.168.122.1")
            add("10.0.0.1")
        }.distinct()

        onLog(LogTag.WLAN, "Suche Sony „An Smartphone senden“ Medienserver (UPnP/DLNA) auf ${candidateIps.joinToString(", ")}…", false)

        val controlUrl = discoverContentDirectoryControlUrl(candidateIps, onLog)
            ?: return@withContext CameraSdScanResult(
                items = emptyList(),
                supported = false,
                message = "Kein Sony „An Smartphone senden“-Medienserver erreichbar.",
            )

        onLog(LogTag.WLAN, "Sony DLNA-Galerie gefunden: $controlUrl – lese SD-Karte…", false)

        val allItems = ArrayList<CameraSdMediaItem>(128)
        val seenUris = HashSet<String>()
        val queue = ArrayDeque<Pair<String, Int>>() // (objectId, depth)
        val visitedContainers = HashSet<String>()
        queue.add("0" to 0)

        while (queue.isNotEmpty() && allItems.size < MAX_DLNA_ITEMS) {
            val (objId, depth) = queue.removeFirst()
            if (!visitedContainers.add(objId)) continue

            val page = browseContainer(controlUrl, objId) ?: continue
            for (item in page.items) {
                if (allItems.size >= MAX_DLNA_ITEMS) break
                if (seenUris.add(item.uri)) {
                    allItems += item
                }
            }
            if (depth < 3) {
                // Neueste Datums-Ordner bei Sony oft am Ende -> rückwärts einreihen für sofort neueste Fotos
                for (childId in page.containers.asReversed()) {
                    if (childId !in visitedContainers) {
                        queue.addLast(childId to (depth + 1))
                    }
                }
            }
        }

        if (allItems.isEmpty()) {
            return@withContext CameraSdScanResult(
                items = emptyList(),
                supported = true,
                sourceLabel = "WLAN „An Smartphone senden“",
                message = "Mit Kamera-Medienserver verbunden, aber keine freigegebenen Fotos/Videos gefunden.",
            )
        }

        // Nach Datum absteigend sortieren (neueste zuerst)
        allItems.sortByDescending { it.createdTime.ifBlank { it.title } }
        val photoCount = allItems.count { it.kind != "movie" }
        val videoCount = allItems.count { it.kind == "movie" }
        onLog(
            LogTag.WLAN,
            "Sony DLNA-Galerie geladen: $photoCount Fotos & $videoCount Videos bereit.",
            false,
        )

        CameraSdScanResult(
            items = allItems,
            supported = true,
            sourceLabel = "WLAN „An Smartphone senden“ · $photoCount Fotos · $videoCount Videos",
            message = "${allItems.size} Original-Dateien kabellos bereit.",
        )
    }

    suspend fun loadThumbnail(item: CameraSdMediaItem): ByteArray? = withContext(Dispatchers.IO) {
        val url = item.thumbnailUrl?.takeIf { it.startsWith("http") } ?: return@withContext null
        runCatching {
            boundClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.bytes()?.takeIf { it.size > 64 }
            }
        }.getOrNull()
    }

    suspend fun downloadToFile(
        item: CameraSdMediaItem,
        destFile: File,
        onProgress: (Int) -> Unit,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!item.downloadUrl.startsWith("http")) return@withContext false
        try {
            downloadClient.newCall(Request.Builder().url(item.downloadUrl).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                val body = resp.body ?: return@withContext false
                val total = body.contentLength().takeIf { it > 0L } ?: item.sizeBytes
                val buf = ByteArray(64 * 1024)
                var readSum = 0L
                var lastPct = -1
                FileOutputStream(destFile).use { out ->
                    body.byteStream().use { inp ->
                        while (isActive) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            readSum += n
                            if (total > 0L) {
                                val pct = ((readSum * 100L) / total).toInt().coerceIn(1, 99)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (!isActive || readSum <= 0L) {
                    runCatching { destFile.delete() }
                    return@withContext false
                }
                onProgress(100)
                val mb = readSum / (1024.0 * 1024.0)
                onLog(
                    LogTag.WLAN,
                    "DLNA HQ-Transfer fertig: ${item.title} (${String.format(Locale.GERMANY, "%.1f", mb)} MB).",
                    false,
                )
                true
            }
        } catch (e: Exception) {
            runCatching { destFile.delete() }
            onLog(LogTag.WLAN, "DLNA Download fehlgeschlagen (${item.title}): ${e.message}", true)
            false
        }
    }

    suspend fun downloadToBytes(
        item: CameraSdMediaItem,
        onProgress: (Int) -> Unit,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): ByteArray? = withContext(Dispatchers.IO) {
        if (!item.downloadUrl.startsWith("http")) return@withContext null
        try {
            downloadClient.newCall(Request.Builder().url(item.downloadUrl).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body ?: return@withContext null
                val total = body.contentLength().takeIf { it > 0L } ?: item.sizeBytes
                val out = ByteArrayOutputStream()
                val buf = ByteArray(32 * 1024)
                var readSum = 0L
                body.byteStream().use { inp ->
                    while (isActive) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        readSum += n
                        if (total > 0L) {
                            onProgress(((readSum * 100L) / total).toInt().coerceIn(1, 99))
                        }
                    }
                }
                onProgress(100)
                val bytes = out.toByteArray()
                onLog(LogTag.WLAN, "DLNA Foto geladen: ${item.title} (${bytes.size / 1024} KB).", false)
                bytes
            }
        } catch (e: Exception) {
            onLog(LogTag.WLAN, "DLNA Foto-Download fehlgeschlagen (${item.title}): ${e.message}", true)
            null
        }
    }

    private fun discoverContentDirectoryControlUrl(
        candidateIps: List<String>,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): String? {
        // 1. SSDP M-SEARCH für UPnP ContentDirectory (Standard bei Sony „An Smartphone senden“)
        val ssdpLocations = ssdpSearchContentDirectory()
        for (loc in ssdpLocations) {
            fetchAndParseControlUrl(loc)?.let { return it }
        }

        // 2. Direkte bekannte Sony ILCE-6600 DLNA-Beschreibungs-URLs prüfen
        val directPaths = listOf(
            64321 to "/DmsDesc.xml",
            64321 to "/dd.xml",
            60151 to "/DmsDesc.xml",
            60151 to "/dd.xml",
            50001 to "/DmsDesc.xml",
        )
        for (ip in candidateIps) {
            for ((port, path) in directPaths) {
                val url = "http://$ip:$port$path"
                fetchAndParseControlUrl(url)?.let { return it }
            }
        }
        onLog(LogTag.WLAN, "Kein UPnP ContentDirectory gefunden (Kamera evtl. nicht im Modus „An Smartphone senden“).", false)
        return null
    }

    private fun ssdpSearchContentDirectory(): List<String> {
        val found = LinkedHashSet<String>()
        val targets = listOf(
            CONTENT_DIR_SERVICE,
            "urn:schemas-upnp-org:device:MediaServer:1",
        )
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket()
            socket.soTimeout = 700
            val group = InetAddress.getByName("239.255.255.250")
            for (st in targets) {
                val msg = buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: 239.255.255.250:1900\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: 1\r\n")
                    append("ST: $st\r\n\r\n")
                }.toByteArray(Charsets.UTF_8)
                socket.send(DatagramPacket(msg, msg.size, group, 1900))
            }
            val buf = ByteArray(2048)
            val deadline = System.currentTimeMillis() + 1100L
            while (System.currentTimeMillis() < deadline) {
                val pkt = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(pkt)
                    val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    text.lineSequence().forEach { line ->
                        if (line.startsWith("LOCATION:", ignoreCase = true)) {
                            val loc = line.substringAfter(':').trim()
                            if (loc.startsWith("http", ignoreCase = true)) found += loc
                        }
                    }
                } catch (_: Exception) {
                    break
                }
            }
        } catch (_: Exception) {
            // Fallback über direkte URLs greift anschließend
        } finally {
            runCatching { socket?.close() }
        }
        return found.toList()
    }

    private fun fetchAndParseControlUrl(descriptionUrl: String): String? {
        val xml = runCatching {
            probeClient.newCall(Request.Builder().url(descriptionUrl).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull() ?: return null

        if (!xml.contains("ContentDirectory", ignoreCase = true)) return null

        return runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xml))
            var inService = false
            var isContentDir = false
            var controlPath = ""
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.substringAfter(':').lowercase(Locale.US)
                        when (tag) {
                            "service" -> {
                                inService = true
                                isContentDir = false
                                controlPath = ""
                            }
                            "servicetype" -> if (inService) {
                                val v = parser.nextText().trim()
                                if (v.contains("ContentDirectory", ignoreCase = true)) {
                                    isContentDir = true
                                }
                            }
                            "controlurl" -> if (inService) {
                                controlPath = parser.nextText().trim()
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = parser.name.substringAfter(':').lowercase(Locale.US)
                        if (tag == "service") {
                            if (isContentDir && controlPath.isNotBlank()) {
                                return@runCatching URI(descriptionUrl).resolve(controlPath).toString()
                            }
                            inService = false
                        }
                    }
                }
                event = parser.next()
            }
            null
        }.getOrNull()
    }

    private fun browseContainer(controlUrl: String, objectId: String): BrowsePage? {
        val escapedId = objectId
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val soapBody = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body>
                <u:Browse xmlns:u="$CONTENT_DIR_SERVICE">
                  <ObjectID>$escapedId</ObjectID>
                  <BrowseFlag>BrowseDirectChildren</BrowseFlag>
                  <Filter>*</Filter>
                  <StartingIndex>0</StartingIndex>
                  <RequestedCount>120</RequestedCount>
                  <SortCriteria></SortCriteria>
                </u:Browse>
              </s:Body>
            </s:Envelope>
        """.trimIndent()

        val req = Request.Builder()
            .url(controlUrl)
            .header("SOAPACTION", "\"$CONTENT_DIR_SERVICE#Browse\"")
            .post(soapBody.toRequestBody(XML_MEDIA_TYPE))
            .build()

        val respXml = runCatching {
            boundClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull() ?: return null

        val didlXml = extractSoapResultTag(respXml) ?: return null
        return parseDidlLite(didlXml)
    }

    private fun extractSoapResultTag(soapXml: String): String? {
        return runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(soapXml))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val tag = parser.name.substringAfter(':')
                    if (tag.equals("Result", ignoreCase = true)) {
                        return@runCatching parser.nextText()
                    }
                }
                event = parser.next()
            }
            null
        }.getOrNull()
    }

    private fun parseDidlLite(didlXml: String): BrowsePage {
        val containers = ArrayList<String>()
        val items = ArrayList<CameraSdMediaItem>()
        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(didlXml))

            var inItem = false
            var itemId = ""
            var title = ""
            var dateStr = ""
            var upnpClass = ""
            var albumArtUrl = ""
            val resList = ArrayList<ResCandidate>()

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.substringAfter(':').lowercase(Locale.US)
                        when (tag) {
                            "container" -> {
                                val cid = parser.getAttributeValue(null, "id").orEmpty()
                                if (cid.isNotBlank()) containers += cid
                            }
                            "item" -> {
                                inItem = true
                                itemId = parser.getAttributeValue(null, "id").orEmpty()
                                title = ""
                                dateStr = ""
                                upnpClass = ""
                                albumArtUrl = ""
                                resList.clear()
                            }
                            "title" -> if (inItem) title = parser.nextText().trim()
                            "date" -> if (inItem) dateStr = parser.nextText().trim()
                            "class" -> if (inItem) upnpClass = parser.nextText().trim()
                            "albumarturi" -> if (inItem) albumArtUrl = parser.nextText().trim()
                            "res" -> if (inItem) {
                                val proto = parser.getAttributeValue(null, "protocolInfo").orEmpty()
                                val size = parser.getAttributeValue(null, "size")?.toLongOrNull() ?: 0L
                                val resolution = parser.getAttributeValue(null, "resolution").orEmpty()
                                val url = parser.nextText().trim()
                                if (url.startsWith("http", ignoreCase = true)) {
                                    resList += ResCandidate(url, proto, size, resolution)
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = parser.name.substringAfter(':').lowercase(Locale.US)
                        if (tag == "item" && inItem) {
                            buildMediaItemFromDidl(itemId, title, dateStr, upnpClass, albumArtUrl, resList)?.let {
                                items += it
                            }
                            inItem = false
                        }
                    }
                }
                event = parser.next()
            }
        }
        return BrowsePage(containers = containers, items = items)
    }

    private fun buildMediaItemFromDidl(
        itemId: String,
        title: String,
        dateStr: String,
        upnpClass: String,
        albumArtUrl: String,
        resList: List<ResCandidate>,
    ): CameraSdMediaItem? {
        if (resList.isEmpty()) return null

        val isMovie = upnpClass.contains("video", ignoreCase = true) ||
            resList.any { it.protocolInfo.contains("video/", ignoreCase = true) } ||
            title.endsWith(".mp4", ignoreCase = true) ||
            title.endsWith(".mov", ignoreCase = true)

        // Thumbnail: bevorzugt JPEG_TN oder kleinste Bild-Resource oder albumArtURI
        val thumbCand = resList.firstOrNull { it.protocolInfo.contains("JPEG_TN", ignoreCase = true) }
            ?: resList.firstOrNull { it.protocolInfo.contains("JPEG_SM", ignoreCase = true) }
            ?: resList.filter { it.protocolInfo.contains("image/", ignoreCase = true) }
                .minByOrNull { if (it.sizeBytes > 0L) it.sizeBytes else Long.MAX_VALUE }

        val thumbUrl = albumArtUrl.takeIf { it.startsWith("http") } ?: thumbCand?.url

        // Original-HQ: für Videos größte video/*-Resource, für Fotos Original / JPEG_LRG / größte nicht-Thumbnail-Resource
        val originalCand = if (isMovie) {
            resList.filter { it.protocolInfo.contains("video/", ignoreCase = true) }
                .maxByOrNull { it.sizeBytes }
                ?: resList.maxByOrNull { it.sizeBytes }
        } else {
            val nonThumb = resList.filterNot {
                it.protocolInfo.contains("JPEG_TN", ignoreCase = true) ||
                    it.protocolInfo.contains("JPEG_SM", ignoreCase = true)
            }
            nonThumb.firstOrNull { it.protocolInfo.contains("JPEG_LRG", ignoreCase = true) }
                ?: nonThumb.maxByOrNull { it.sizeBytes }
                ?: resList.maxByOrNull { it.sizeBytes }
        } ?: resList.first()

        val cleanName = title.ifBlank {
            originalCand.url.substringAfterLast('/').substringBefore('?').ifBlank { "SONY_$itemId" }
        }
        val ext = cleanName.substringAfterLast('.', if (isMovie) "MP4" else "JPG").uppercase(Locale.US)
        val sizeStr = if (originalCand.sizeBytes > 0L) {
            val mb = originalCand.sizeBytes / (1024.0 * 1024.0)
            if (mb >= 1.0) String.format(Locale.GERMANY, "%.1f MB", mb)
            else "${(originalCand.sizeBytes / 1024L).coerceAtLeast(1L)} KB"
        } else ""

        val resHint = buildString {
            when {
                originalCand.resolution.isNotBlank() -> append(originalCand.resolution)
                isMovie -> append("Original-Video")
                else -> append("Original-Foto")
            }
            if (sizeStr.isNotBlank()) append(" · $sizeStr")
        }

        return CameraSdMediaItem(
            uri = "dlna://${itemId.ifBlank { originalCand.url }}",
            title = cleanName,
            kind = if (isMovie) "movie" else "still",
            createdTime = dateStr.take(19).replace("T", " "),
            downloadUrl = originalCand.url,
            thumbnailUrl = thumbUrl,
            fileExt = ext,
            resolutionHint = resHint,
            sizeBytes = originalCand.sizeBytes,
            sourceKind = "wifi_dlna",
            mtpObjectHandle = 0,
        )
    }
}
