package de.alphaview.monitor.transport.wifi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import de.alphaview.monitor.data.PhotoCacheRepository
import de.alphaview.monitor.model.ActiveTransportKind
import de.alphaview.monitor.model.CachedPhoto
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.FocusMode
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.LogTag
import de.alphaview.monitor.model.ShootMode
import de.alphaview.monitor.model.TouchAfPoint
import de.alphaview.monitor.transport.CameraTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Hochstabiler Sony ScalarWebAPI (JSON-RPC 1.0) WLAN-Transport für die ILCE-6600:
 * - Selbstheilender LiveView-Stream: startet bei Socket-Abbruch nach Fotos oder App-Wechsel
 *   automatisch per startLiveview neu (<500ms) ohne Neuverbindung.
 * - Drei getrennte OkHttpClients (LiveView-Stream / schnelle Steuerung / Original-HQ-Download),
 *   damit Foto-Downloads niemals das Livebild oder die Drehregler blockieren.
 * - Optimistische Parameter-Sperre (1.8s) + Latest-Wins RPC-Entprellung: Drehregler für Blende,
 *   ISO, Zeit und EV springen NIE durch verspätete getEvent-Polls zurück.
 * - RGB_565 Hardware-Dekodierung (50 % weniger RAM, maximale 25–30 FPS Stabilität auf Pixel 7a).
 */
class SonyWifiTransport(
    context: Context,
    private val photoCache: PhotoCacheRepository,
) : CameraTransport {

    override val kind = ActiveTransportKind.WIFI
    private val wifiBinder = WifiNetworkBinder(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val rpcId = AtomicInteger(1)

    private val _state = MutableStateFlow(CameraState(activeTransport = ActiveTransportKind.WIFI))
    override val state: StateFlow<CameraState> = _state.asStateFlow()

    private val _frames = MutableSharedFlow<LiveViewFrame>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val liveViewFrames: Flow<LiveViewFrame> = _frames.asSharedFlow()

    private val _downloadedPhotos = MutableSharedFlow<CachedPhoto>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val downloadedPhotos: Flow<CachedPhoto> = _downloadedPhotos.asSharedFlow()

    @Volatile
    private var rpcClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null, 3L, 5L, 4L)
    @Volatile
    private var liveViewClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null, 4L, 6L, 4L)
    @Volatile
    private var downloadClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null, 5L, 30L, 10L)

    @Volatile
    private var endpointUrl: String = ""
    @Volatile
    private var lastCameraIp: String = "192.168.122.1"
    @Volatile
    private var shouldStayConnected: Boolean = false
    private val lastFrameMs = AtomicLong(0L)

    private var liveViewJob: Job? = null
    private var eventJob: Job? = null
    private var recTimerJob: Job? = null
    private var logSink: (LogTag, String, Boolean) -> Unit = { _, _, _ -> }

    // Optimistische Parameter-Sperren verhindern das Zurückspringen von Blende/ISO/Zeit/EV durch getEvent
    private val paramLockUntilMs = ConcurrentHashMap<String, Long>()
    private val pendingParamJobs = ConcurrentHashMap<String, Job>()

    private var targetSsid: String = "DIRECT-3KE1:ILCE-6600"
    private var targetPassword: String = "5nwSWMXQw"

    fun configureWifiCredentials(ssid: String, password: String) {
        targetSsid = ssid.ifBlank { "DIRECT-3KE1:ILCE-6600" }
        targetPassword = password
    }

    private fun rebuildClientsForNetwork(network: android.net.Network?) {
        rpcClient = wifiBinder.createBoundOkHttpClient(network, connectTimeoutSec = 3L, readTimeoutSec = 5L, writeTimeoutSec = 4L)
        liveViewClient = wifiBinder.createBoundOkHttpClient(network, connectTimeoutSec = 4L, readTimeoutSec = 6L, writeTimeoutSec = 4L)
        downloadClient = wifiBinder.createBoundOkHttpClient(network, connectTimeoutSec = 5L, readTimeoutSec = 30L, writeTimeoutSec = 10L)
    }

    override suspend fun connect(
        cameraIp: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        logSink = onLog
        shouldStayConnected = true
        val resolvedIp = cameraIp.ifBlank { "192.168.122.1" }
        lastCameraIp = resolvedIp

        onLog(LogTag.WLAN, "Prüfe bestehendes Kamera-WLAN oder verbinde direkt mit $targetSsid…", false)
        val bindResult = wifiBinder.bindToCameraWifi(ssid = targetSsid, passphrase = targetPassword)
        onLog(LogTag.WLAN, bindResult.diagnostics, bindResult.network == null)
        if (bindResult.network == null) {
            onLog(
                LogTag.WLAN,
                "WLAN $targetSsid nicht gebunden. Bitte an der ILCE-6600 „Smartphone-Steuerung“ aktivieren und Systemdialog bestätigen.",
                true,
            )
        }
        rebuildClientsForNetwork(bindResult.network)

        onLog(LogTag.WLAN, "Prüfe Sony ScalarWebAPI parallel (:10000, :8080 & SSDP) auf $resolvedIp…", false)
        val discovered = discoverEndpoint(resolvedIp)
        if (discovered == null) {
            onLog(LogTag.WLAN, "Keine Sony ScalarWebAPI erreichbar unter $resolvedIp (:10000 / :8080). Ist das Handy im WLAN $targetSsid?", true)
            _state.value = _state.value.copy(connected = false, statusText = "WLAN-Kamera nicht gefunden")
            shouldStayConnected = false
            return@withContext false
        }

        endpointUrl = discovered
        onLog(LogTag.WLAN, "Kamera-Endpunkt erkannt: $endpointUrl", false)

        val apiList = callRpc("getAvailableApiList")?.optJSONArray(0)
        val availableApis = buildSet {
            if (apiList != null) {
                for (i in 0 until apiList.length()) add(apiList.optString(i))
            }
        }
        if ("startRecMode" in availableApis) {
            callRpc("startRecMode")
        }
        callRpc("setPostviewImageSize", JSONArray().put("Original"))

        val liveUrl = requestLiveViewUrl()
        _state.value = _state.value.copy(
            connected = true,
            statusText = "WLAN aktiv ($resolvedIp)",
            supportsFocusPull = false,
            shootModeSupported = "setShootMode" in availableApis || availableApis.isEmpty(),
        )

        lastFrameMs.set(System.currentTimeMillis())
        startSelfHealingLiveView(liveUrl)
        startEventPolling()
        true
    }

    override suspend fun disconnect() {
        shouldStayConnected = false
        liveViewJob?.cancel()
        eventJob?.cancel()
        recTimerJob?.cancel()
        pendingParamJobs.values.forEach { it.cancel() }
        pendingParamJobs.clear()
        wifiBinder.unbind()
        _state.value = _state.value.copy(connected = false, isRecording = false, recSeconds = 0, fps = 0)
    }

    /**
     * Wird bei App-Rückkehr (ON_RESUME) oder nach Foto-Download aufgerufen:
     * Prüft sofort die WLAN-Bindung und startet den LiveView-Stream lautlos neu,
     * falls Android oder die Kamera den Stream kurz pausiert haben.
     */
    override suspend fun ensureStreamAlive() = withContext(Dispatchers.IO) {
        if (!shouldStayConnected || endpointUrl.isBlank()) return@withContext
        val net = wifiBinder.ensureProcessBound()
        if (net != null) {
            rebuildClientsForNetwork(net)
        }
        val staleMs = System.currentTimeMillis() - lastFrameMs.get()
        if (liveViewJob?.isActive != true || staleMs > 2200L) {
            logSink(LogTag.WLAN, "Prüfe LiveView nach Rückkehr – stelle Stream nahtlos wieder her…", false)
            val freshUrl = requestLiveViewUrl()
            startSelfHealingLiveView(freshUrl)
        }
        if (eventJob?.isActive != true) {
            startEventPolling()
        }
    }

    private fun requestLiveViewUrl(): String {
        val url = callRpc("startLiveview")?.optString(0).orEmpty()
        if (url.startsWith("http")) return url
        // Manche Sony-Zustände brauchen nach Foto-Download zuerst startRecMode
        callRpc("startRecMode")
        return callRpc("startLiveview")?.optString(0).orEmpty()
    }

    private fun syncRecTimer(recording: Boolean) {
        if (recording && recTimerJob?.isActive != true) {
            recTimerJob = scope.launch {
                while (isActive && _state.value.isRecording) {
                    delay(1000L)
                    _state.value = _state.value.copy(recSeconds = _state.value.recSeconds + 1)
                }
            }
        } else if (!recording) {
            recTimerJob?.cancel()
            recTimerJob = null
        }
    }

    private suspend fun discoverEndpoint(ip: String): String? = coroutineScope {
        val port10000 = async { probeCameraUrl("http://$ip:10000/sony/camera") }
        val port8080 = async { probeCameraUrl("http://$ip:8080/sony/camera") }
        val ssdp = async { runSsdpDiscovery() }
        port10000.await()?.also { port8080.cancel(); ssdp.cancel() }
            ?: port8080.await()?.also { ssdp.cancel() }
            ?: ssdp.await()
    }

    private fun runSsdpDiscovery(): String? = runCatching {
        val mSearch = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: 239.255.255.250:1900\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 1\r\n")
            append("ST: urn:schemas-sony-com:service:ScalarWebAPI:1\r\n\r\n")
        }.toByteArray()

        DatagramSocket().use { socket ->
            socket.soTimeout = 1400
            val group = InetAddress.getByName("239.255.255.250")
            socket.send(DatagramPacket(mSearch, mSearch.size, group, 1900))
            val buf = ByteArray(2048)
            val reply = DatagramPacket(buf, buf.size)
            socket.receive(reply)
            val text = String(reply.data, 0, reply.length)
            val ddUrl = Regex("(?i)LOCATION:\\s*(http\\S+)").find(text)?.groupValues?.get(1)
                ?: return@use null
            val xml = rpcClient.newCall(Request.Builder().url(ddUrl).build()).execute()
                .use { it.body?.string().orEmpty() }
            val actionBase = Regex("<av:X_ScalarWebAPI_ActionList_URL>(.*?)</av:X_ScalarWebAPI_ActionList_URL>")
                .find(xml)?.groupValues?.get(1)?.trimEnd('/') ?: return@use null
            "$actionBase/camera"
        }
    }.getOrNull()

    private fun probeCameraUrl(url: String): String? = runCatching {
        val body = JSONObject()
            .put("method", "getAvailableApiList")
            .put("params", JSONArray())
            .put("id", rpcId.getAndIncrement())
            .put("version", "1.0")
            .toString()
            .toRequestBody("application/json".toMediaType())
        rpcClient.newCall(Request.Builder().url(url).post(body).build()).execute().use { resp ->
            if (resp.isSuccessful) url else null
        }
    }.getOrNull()

    private fun callRpcFull(method: String, params: JSONArray = JSONArray()): JSONObject? = runCatching {
        val payload = JSONObject()
            .put("method", method)
            .put("params", params)
            .put("id", rpcId.getAndIncrement())
            .put("version", "1.0")
            .toString()
            .toRequestBody("application/json".toMediaType())

        rpcClient.newCall(Request.Builder().url(endpointUrl).post(payload).build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (raw.isBlank()) null else JSONObject(raw)
        }
    }.getOrNull()

    private fun callRpc(method: String, params: JSONArray = JSONArray()): JSONArray? {
        return callRpcFull(method, params)?.optJSONArray("result")
    }

    /**
     * Selbstheilender Sony LiveView Stream-Parser:
     * Wenn die ILCE-6600 den Socket nach einem Foto-Download oder kurzem Fensterwechsel
     * schließt ("Software caused connection abort"), startet AlphaView den Stream
     * automatisch und ohne Benutzeraktion in <500ms neu.
     */
    private fun startSelfHealingLiveView(initialUrl: String) {
        liveViewJob?.cancel()
        liveViewJob = scope.launch {
            var currentUrl = initialUrl
            var reusableJpegBuffer = ByteArray(256 * 1024)
            val payloadHeader = ByteArray(128)
            val decodeOpts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            var consecutiveFailures = 0

            while (isActive && shouldStayConnected) {
                if (!currentUrl.startsWith("http")) {
                    val net = wifiBinder.ensureProcessBound()
                    if (net != null) rebuildClientsForNetwork(net)
                    currentUrl = requestLiveViewUrl()
                    if (!currentUrl.startsWith("http")) {
                        consecutiveFailures++
                        _state.value = _state.value.copy(
                            fps = 0,
                            statusText = "Stelle Livebild wieder her…",
                        )
                        delay((500L * consecutiveFailures).coerceAtMost(2000L))
                        continue
                    }
                }

                var frameCount = 0
                var fpsWindowStart = System.currentTimeMillis()
                var receivedAnyFrame = false

                val streamOutcome = runCatching {
                    liveViewClient.newCall(Request.Builder().url(currentUrl).build()).execute().use { resp ->
                        val bodyStream = resp.body?.byteStream() ?: error("Leerer LiveView-Stream")
                        val stream = DataInputStream(BufferedInputStream(bodyStream, 64 * 1024))
                        while (isActive && shouldStayConnected) {
                            val startByte = stream.readUnsignedByte()
                            if (startByte != 0xFF) continue
                            val payloadType = stream.readUnsignedByte()
                            val seq = stream.readUnsignedShort()
                            val timestamp = stream.readInt().toLong() and 0xFFFFFFFFL

                            stream.readFully(payloadHeader)
                            val validMagic = payloadHeader[0].toInt() == 0x24 &&
                                payloadHeader[1].toInt() == 0x35 &&
                                payloadHeader[2].toInt() == 0x68 &&
                                payloadHeader[3].toInt() == 0x79
                            if (!validMagic) continue

                            val jpegSize = ((payloadHeader[4].toInt() and 0xFF) shl 16) or
                                ((payloadHeader[5].toInt() and 0xFF) shl 8) or
                                (payloadHeader[6].toInt() and 0xFF)
                            val paddingSize = payloadHeader[7].toInt() and 0xFF

                            if (jpegSize <= 0 || jpegSize > 4 * 1024 * 1024) continue
                            if (jpegSize > reusableJpegBuffer.size) {
                                reusableJpegBuffer = ByteArray(jpegSize + 16384)
                            }
                            stream.readFully(reusableJpegBuffer, 0, jpegSize)
                            if (paddingSize > 0) stream.skipBytes(paddingSize)

                            if (payloadType == 0x01) {
                                val bmp = BitmapFactory.decodeByteArray(reusableJpegBuffer, 0, jpegSize, decodeOpts)
                                if (bmp != null) {
                                    val now = System.currentTimeMillis()
                                    lastFrameMs.set(now)
                                    if (!receivedAnyFrame) {
                                        receivedAnyFrame = true
                                        consecutiveFailures = 0
                                        _state.value = _state.value.copy(
                                            connected = true,
                                            statusText = "WLAN aktiv ($lastCameraIp)",
                                        )
                                    }
                                    _frames.tryEmit(LiveViewFrame(bmp, seq, timestamp))
                                    frameCount++
                                    if (now - fpsWindowStart >= 1000L) {
                                        _state.value = _state.value.copy(fps = frameCount)
                                        frameCount = 0
                                        fpsWindowStart = now
                                    }
                                }
                            }
                        }
                    }
                }

                if (!isActive || !shouldStayConnected) break

                consecutiveFailures++
                val reason = streamOutcome.exceptionOrNull()?.message ?: "Stream beendet"
                if (consecutiveFailures == 1) {
                    logSink(LogTag.WLAN, "LiveView kurz unterbrochen ($reason) – automatischer Neustart…", false)
                } else if (consecutiveFailures % 4 == 0) {
                    logSink(LogTag.WLAN, "Warte auf ILCE-6600 LiveView (Versuch $consecutiveFailures)…", true)
                }

                _state.value = _state.value.copy(fps = 0)
                // URL neu anfordern, da die Sony-Kamera nach Foto-Aufnahme eine frische Session will
                currentUrl = ""
                delay(if (consecutiveFailures <= 2) 320L else (consecutiveFailures * 350L).coerceAtMost(1800L))
            }
        }
    }

    private fun startEventPolling() {
        eventJob?.cancel()
        eventJob = scope.launch {
            while (isActive && shouldStayConnected) {
                val res = callRpc("getEvent", JSONArray().put(false))
                if (res != null) {
                    parseSonyEventArray(res)
                }
                delay(550L)
            }
        }
    }

    private fun isParamLocked(key: String): Boolean {
        val until = paramLockUntilMs[key] ?: return false
        return System.currentTimeMillis() < until
    }

    private fun lockParam(key: String, durationMs: Long = 1800L) {
        paramLockUntilMs[key] = System.currentTimeMillis() + durationMs
    }

    private fun scheduleCoalescedRpc(key: String, method: String, paramsBuilder: () -> JSONArray) {
        lockParam(key)
        pendingParamJobs[key]?.cancel()
        pendingParamJobs[key] = scope.launch {
            delay(85L)
            callRpc(method, paramsBuilder())
            lockParam(key, 1200L)
        }
    }

    private fun parseSonyEventArray(events: JSONArray) {
        var cur = _state.value
        for (i in 0 until events.length()) {
            val obj = events.optJSONObject(i) ?: continue
            when (obj.optString("type")) {
                "fNumber" -> {
                    val candidates = obj.optJSONArray("fNumberCandidates").toStringList(cur.apertureCandidates)
                    cur = if (isParamLocked("aperture")) {
                        cur.copy(apertureCandidates = candidates)
                    } else {
                        cur.copy(
                            fNumber = obj.optString("currentFNumber", cur.fNumber),
                            apertureCandidates = candidates,
                        )
                    }
                }
                "shutterSpeed" -> {
                    val candidates = obj.optJSONArray("shutterSpeedCandidates").toStringList(cur.shutterCandidates)
                    cur = if (isParamLocked("shutter")) {
                        cur.copy(shutterCandidates = candidates)
                    } else {
                        cur.copy(
                            shutterSpeed = obj.optString("currentShutterSpeed", cur.shutterSpeed),
                            shutterCandidates = candidates,
                        )
                    }
                }
                "isoSpeedRate" -> {
                    val candidates = obj.optJSONArray("isoSpeedRateCandidates").toStringList(cur.isoCandidates)
                    cur = if (isParamLocked("iso")) {
                        cur.copy(isoCandidates = candidates)
                    } else {
                        cur.copy(
                            iso = obj.optString("currentIsoSpeedRate", cur.iso),
                            isoCandidates = candidates,
                        )
                    }
                }
                "exposureMode" -> {
                    if (!isParamLocked("mode")) {
                        val m = obj.optString("currentExposureMode")
                        ExposureMode.entries.firstOrNull { it.code.equals(m, true) }?.let {
                            cur = cur.copy(exposureMode = it)
                        }
                    }
                }
                "shootMode" -> {
                    if (!isParamLocked("shootMode")) {
                        val sm = obj.optString("currentShootMode")
                        if (sm.equals("movie", ignoreCase = true)) {
                            cur = cur.copy(shootMode = ShootMode.MOVIE)
                        } else if (sm.equals("still", ignoreCase = true)) {
                            cur = cur.copy(shootMode = ShootMode.STILL)
                        }
                    }
                }
                "exposureCompensation" -> {
                    if (!isParamLocked("ev")) {
                        val idx = obj.optInt("currentExposureCompensation", 0)
                        val evFloat = idx / 3f
                        val evText = if (evFloat > 0.05f) "+%.1f".format(java.util.Locale.US, evFloat)
                        else "%.1f".format(java.util.Locale.US, evFloat)
                        cur = cur.copy(ev = evText)
                    }
                }
                "focusMode" -> {
                    val fm = obj.optString("currentFocusMode")
                    FocusMode.entries.firstOrNull { it.code.equals(fm, true) }?.let {
                        cur = cur.copy(focusMode = it)
                    }
                }
                "batteryInfo" -> {
                    val arr = obj.optJSONArray("batteryInfo")
                    val first = arr?.optJSONObject(0)
                    val numer = first?.optInt("levelNumer", -1) ?: -1
                    val denom = first?.optInt("levelDenom", 100) ?: 100
                    if (numer >= 0 && denom > 0) {
                        cur = cur.copy(batteryPercent = ((numer * 100) / denom).coerceIn(0, 100))
                    }
                }
                "cameraStatus" -> {
                    val st = obj.optString("cameraStatus")
                    val rec = st.equals("MovieRecording", ignoreCase = true)
                    cur = cur.copy(isRecording = rec, recSeconds = if (rec) cur.recSeconds else 0)
                    syncRecTimer(rec)
                }
                "takePicture" -> {
                    val urls = obj.optJSONArray("takePictureUrl")
                    val postviewUrl = urls?.optString(0).orEmpty()
                    if (postviewUrl.startsWith("http")) {
                        downloadPostviewAsync(postviewUrl, cur)
                    }
                }
            }
        }
        _state.value = cur
    }

    private fun downloadPostviewAsync(url: String, snapshot: CameraState) {
        scope.launch {
            runCatching {
                downloadClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    val bytes = resp.body?.bytes() ?: return@use
                    val cached = photoCache.ingestOriginalHqJpeg(
                        originalBytes = bytes,
                        shutter = snapshot.shutterSpeed,
                        fNumber = snapshot.fNumber,
                        iso = snapshot.iso,
                        ev = snapshot.ev,
                    )
                    logSink(LogTag.WLAN, "Original-HQ Foto geladen (${bytes.size / 1024} KB).", false)
                    _downloadedPhotos.tryEmit(cached)
                }
            }.onFailure { err ->
                logSink(LogTag.WLAN, "Foto-Download fehlgeschlagen: ${err.message}", true)
            }

            // Sicherstellen, dass der LiveView-Stream nach dem Foto-Transfer sofort weiterläuft!
            delay(350L)
            if (shouldStayConnected && System.currentTimeMillis() - lastFrameMs.get() > 1400L) {
                ensureStreamAlive()
            }
        }
    }

    override suspend fun setShootMode(mode: ShootMode): Boolean = withContext(Dispatchers.IO) {
        lockParam("shootMode", 2000L)
        val previous = _state.value.shootMode
        _state.value = _state.value.copy(shootMode = mode)
        val resp = callRpcFull("setShootMode", JSONArray().put(mode.sonyCode))
        val hasError = resp == null || resp.has("error")
        if (hasError) {
            logSink(
                LogTag.WLAN,
                "Hinweis: Moduswahlrad an der ILCE-6600 steuert Foto/Video direkt – App wechselt Steueransicht auf ${mode.label}.",
                false,
            )
            // Wir belassen die App-Steueransicht auf dem gewählten Modus (Foto vs. Video-Auslöser),
            // da REC (startMovieRec) auf der ILCE-6600 auch im Foto-Modus funktioniert.
            return@withContext previous != mode
        }
        logSink(LogTag.WLAN, "Aufnahmemodus auf ${mode.label} umgestellt.", false)
        // Nach Moduswechsel kurz prüfen, ob LiveView eine neue URL liefert
        delay(250L)
        if (System.currentTimeMillis() - lastFrameMs.get() > 1200L) {
            ensureStreamAlive()
        }
        true
    }

    override suspend fun setExposureMode(mode: ExposureMode) {
        lockParam("mode")
        _state.value = _state.value.copy(exposureMode = mode)
        withContext(Dispatchers.IO) { callRpc("setExposureMode", JSONArray().put(mode.code)) }
    }

    override suspend fun setShutterSpeed(value: String) {
        _state.value = _state.value.copy(shutterSpeed = value)
        scheduleCoalescedRpc("shutter", "setShutterSpeed") { JSONArray().put(value) }
    }

    override suspend fun setFNumber(value: String) {
        _state.value = _state.value.copy(fNumber = value)
        scheduleCoalescedRpc("aperture", "setFNumber") { JSONArray().put(value) }
    }

    override suspend fun setIso(value: String) {
        _state.value = _state.value.copy(iso = value)
        scheduleCoalescedRpc("iso", "setIsoSpeedRate") { JSONArray().put(value) }
    }

    override suspend fun setEv(value: String) {
        _state.value = _state.value.copy(ev = value)
        val idx = ((value.replace("+", "").toFloatOrNull() ?: 0f) * 3f).roundToInt()
        scheduleCoalescedRpc("ev", "setExposureCompensation") { JSONArray().put(idx) }
    }

    override suspend fun setFocusMode(mode: FocusMode) {
        _state.value = _state.value.copy(focusMode = mode)
        withContext(Dispatchers.IO) { callRpc("setFocusMode", JSONArray().put(mode.code)) }
    }

    override suspend fun setTouchAf(normX: Float, normY: Float) {
        _state.value = _state.value.copy(touchAf = TouchAfPoint(normX, normY))
        withContext(Dispatchers.IO) {
            callRpc("setTouchAFPosition", JSONArray().put(normX * 100.0).put(normY * 100.0))
        }
    }

    override suspend fun setHalfPress(active: Boolean) {
        _state.value = _state.value.copy(halfPressActive = active)
        withContext(Dispatchers.IO) {
            callRpc(if (active) "actHalfPressShutter" else "cancelHalfPressShutter")
        }
    }

    override suspend fun zoomStep(directionIn: Boolean) {
        withContext(Dispatchers.IO) {
            callRpc("actZoom", JSONArray().put(if (directionIn) "in" else "out").put("1shot"))
        }
    }

    override suspend fun pullFocus(step: Int) {
        logSink(LogTag.WLAN, "Focus Pull erfordert USB-OTG (PTP 0xD2D1).", false)
    }

    override suspend fun toggleMovieRec() {
        val next = !_state.value.isRecording
        _state.value = _state.value.copy(isRecording = next, recSeconds = 0)
        syncRecTimer(next)
        withContext(Dispatchers.IO) { callRpc(if (next) "startMovieRec" else "stopMovieRec") }
    }

    override suspend fun actTakePicture() {
        withContext(Dispatchers.IO) {
            val res = callRpc("actTakePicture")
            val url = res?.optJSONArray(0)?.optString(0).orEmpty()
            if (url.startsWith("http")) {
                downloadPostviewAsync(url, _state.value)
            }
        }
    }

    private fun JSONArray?.toStringList(fallback: List<String>): List<String> {
        if (this == null || length() == 0) return fallback
        return List(length()) { optString(it) }.filter { it.isNotBlank() }
    }
}
