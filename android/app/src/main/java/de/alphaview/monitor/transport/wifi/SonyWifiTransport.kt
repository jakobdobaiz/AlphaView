package de.alphaview.monitor.transport.wifi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import de.alphaview.monitor.data.PhotoCacheRepository
import de.alphaview.monitor.model.ActiveTransportKind
import de.alphaview.monitor.model.CachedPhoto
import de.alphaview.monitor.model.CameraFocusFrame
import de.alphaview.monitor.model.CameraSdMediaItem
import de.alphaview.monitor.model.CameraSdScanResult
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.FocusFrameCategory
import de.alphaview.monitor.model.FocusFrameState
import de.alphaview.monitor.model.FocusLockStatus
import de.alphaview.monitor.model.FocusMode
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.LogTag
import de.alphaview.monitor.model.MeteringMode
import de.alphaview.monitor.model.PostviewTransferQuality
import de.alphaview.monitor.model.RecordingState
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
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

sealed interface CaptureEvent {
    data class PhotoReady(val photo: CachedPhoto) : CaptureEvent
    data class CaptureError(val message: String) : CaptureEvent
}

/**
 * Hochstabiler Sony ScalarWebAPI (JSON-RPC 1.0) WLAN-Transport für die ILCE-6600:
 * - Selbstheilender LiveView-Stream (<350ms Neustart bei Unterbrechung nach Fotos oder App-Wechsel)
 * - Echte Echtzeit-Latenzmessung (ms) & WLAN-Signalstärke (dBm / Balken)
 * - Vollautomatische Kamera-Moduserkennung (M, A, S, P, AUTO, SCN, Video, S&Q, PANO…) direkt vom Wahlrad
 * - Blitzschneller Foto-Auslöser mit awaitTakePicture (40403-Handling) + 2M Schnellvorschau (~0.3s)
 *   oder Original-HQ-Transfer im Hintergrund ohne den Auslöser zu blockieren.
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

    private val _captureEvents = MutableSharedFlow<CaptureEvent>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val captureEvents: Flow<CaptureEvent> = _captureEvents.asSharedFlow()

    fun hasExistingCameraWifi(): Boolean = wifiBinder.hasExistingCameraWifi()

    @Volatile
    private var rpcClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null, 3L, 4L, 4L)
    @Volatile
    private var captureClient: OkHttpClient = rpcClient.newBuilder().readTimeout(6L, TimeUnit.SECONDS).build()
    @Volatile
    private var liveViewClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null, 4L, 6L, 4L)
    @Volatile
    private var downloadClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null, 5L, 120L, 15L)

    @Volatile
    private var endpointUrl: String = ""
    @Volatile
    private var lastCameraIp: String = "192.168.122.1"
    @Volatile
    private var shouldStayConnected: Boolean = false
    @Volatile
    private var smoothedLatencyMs: Float = -1f
    @Volatile
    private var postviewQuality: PostviewTransferQuality = PostviewTransferQuality.FAST_2M
    @Volatile
    private var releasePriorityFallback: Boolean = true
    @Volatile
    private var lastCameraStatus: String = "IDLE"
    @Volatile
    private var availableApis: Set<String> = emptySet()
    @Volatile
    private var eventApiVersion: String = "1.0"
    private val rpcLock = Any()
    private val lastFrameMs = AtomicLong(0L)
    private val pauseEventPollingUntilMs = AtomicLong(0L)
    private val shutterInFlight = AtomicBoolean(false)
    private val recTransitionInFlight = AtomicBoolean(false)
    private val recentDownloadedUrls = ConcurrentHashMap<String, Long>()

    private var liveViewJob: Job? = null
    private var eventJob: Job? = null
    private var recTimerJob: Job? = null
    private var logSink: (LogTag, String, Boolean) -> Unit = { _, _, _ -> }

    private val paramLockUntilMs = ConcurrentHashMap<String, Long>()
    private val pendingParamJobs = ConcurrentHashMap<String, Job>()
    @Volatile
    private var evStepDivisor: Float = 3f

    private var targetSsid: String = ""
    private var targetPassword: String = ""

    fun configureWifiCredentials(ssid: String, password: String) {
        targetSsid = ssid.trim()
        targetPassword = password
    }

    fun configureReleasePriorityFallback(enabled: Boolean) {
        releasePriorityFallback = enabled
    }

    fun configurePostviewQuality(quality: PostviewTransferQuality) {
        postviewQuality = quality
        if (shouldStayConnected && endpointUrl.isNotBlank()) {
            scope.launch {
                callRpc("setPostviewImageSize", JSONArray().put(quality.sonyValue))
            }
        }
    }

    private fun rebuildClientsForNetwork(network: android.net.Network?) {
        val baseRpc = wifiBinder.createBoundOkHttpClient(network, connectTimeoutSec = 3L, readTimeoutSec = 4L, writeTimeoutSec = 4L)
        rpcClient = baseRpc
        // Teilt sich den warmen Keep-Alive ConnectionPool mit rpcClient -> 0ms TCP-Handshake & knackige 6s-Grenze gegen Hänger!
        captureClient = baseRpc.newBuilder().readTimeout(6L, TimeUnit.SECONDS).build()
        liveViewClient = wifiBinder.createBoundOkHttpClient(network, connectTimeoutSec = 4L, readTimeoutSec = 6L, writeTimeoutSec = 4L)
        downloadClient = wifiBinder.createBoundOkHttpClient(network, connectTimeoutSec = 5L, readTimeoutSec = 120L, writeTimeoutSec = 15L)
    }

    override suspend fun connect(
        cameraIp: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        logSink = onLog
        shouldStayConnected = true
        smoothedLatencyMs = -1f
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
            _state.value = _state.value.copy(
                connected = false,
                statusText = "WLAN-Kamera nicht gefunden",
                wifiSignalBars = 0,
                latencyMs = null,
            )
            shouldStayConnected = false
            return@withContext false
        }

        endpointUrl = discovered
        onLog(LogTag.WLAN, "Kamera-Endpunkt erkannt: $endpointUrl", false)

        val parsedApis = refreshAvailableApisInternal()
        if ("startRecMode" in parsedApis) {
            callRpc("startRecMode")
            refreshAvailableApisInternal()
        }
        val activeApis = availableApis
        if ("setPostviewImageSize" in activeApis || activeApis.isEmpty()) {
            callRpc("setPostviewImageSize", JSONArray().put(postviewQuality.sonyValue))
        }
        // Kamera-Fokusrahmen & Gesichtserkennung (Payload Type 0x02) im LiveView-Stream aktivieren!
        if ("setLiveviewFrameInfo" in activeApis || activeApis.isEmpty()) {
            callRpc("setLiveviewFrameInfo", JSONArray().put(JSONObject().put("frameInfo", true)))
        }

        // Initialen Aufnahmemodus (Foto vs. Video) und Wahlradmodus explizit auslesen
        val initialShootStr = if ("getShootMode" in activeApis || activeApis.isEmpty()) {
            callRpc("getShootMode")?.optString(0).orEmpty().lowercase()
        } else ""
        val initialExpStr = if ("getExposureMode" in activeApis || activeApis.isEmpty()) {
            callRpc("getExposureMode")?.optString(0).orEmpty()
        } else ""

        // Verfügbare Weißabgleich-Modi einmalig abfragen
        val wbResp = if ("getAvailableWhiteBalance" in activeApis || activeApis.isEmpty()) {
            callRpc("getAvailableWhiteBalance")
        } else null
        val initialWb = wbResp?.optJSONObject(0)?.optString("whiteBalanceMode").orEmpty()
        val initialWbCandidates = buildList {
            val arr = wbResp?.optJSONArray(1)
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i)?.optString("whiteBalanceMode").orEmpty()
                    if (m.isNotBlank()) add(m)
                }
            }
        }

        val (bars, rssi) = wifiBinder.readWifiSignal()
        val liveUrl = requestLiveViewUrl()
        var initState = applyAvailableApis(
            base = _state.value.copy(
                connected = true,
                statusText = "WLAN aktiv ($resolvedIp)",
                wifiSignalBars = bars.coerceAtLeast(1),
                wifiRssiDbm = rssi,
                latencyMs = if (smoothedLatencyMs > 0f) smoothedLatencyMs.roundToInt() else null,
                supportsFocusPull = false,
                whiteBalance = initialWb.ifBlank { _state.value.whiteBalance },
                whiteBalanceCandidates = if (initialWbCandidates.isNotEmpty()) initialWbCandidates else _state.value.whiteBalanceCandidates,
            ),
            apis = activeApis,
            explicitShootMode = null,
        )
        if (initialShootStr.contains("movie") || initialShootStr.contains("video")) {
            initState = initState.copy(shootMode = ShootMode.MOVIE, cameraModeLabel = "Video")
        } else if (initialShootStr == "still" || initialShootStr.contains("interval")) {
            initState = initState.copy(shootMode = ShootMode.STILL)
        }
        if (initialExpStr.isNotBlank()) {
            val (mappedEnum, displayLabel) = mapSonyExposureMode(initialExpStr)
            val expIsMovie = initialExpStr.lowercase().let { it.contains("movie") || it.contains("s&q") || it.contains("slow") }
            val resolvedShoot = when {
                initialShootStr.contains("movie") || initialShootStr.contains("video") || expIsMovie -> ShootMode.MOVIE
                initialShootStr == "still" || initialShootStr.contains("interval") -> ShootMode.STILL
                else -> ShootMode.STILL
            }
            initState = initState.copy(
                exposureMode = mappedEnum,
                shootMode = resolvedShoot,
                cameraModeLabel = if (resolvedShoot == ShootMode.MOVIE && displayLabel != "S&Q") "Video" else displayLabel,
            )
        }
        _state.value = initState

        // Beste getEvent-Version aushandeln (1.3 -> 1.2 -> 1.1 -> 1.0) für zuverlässigen Fokusstatus, Modus & Akku!
        negotiateEventApiVersion(bars, rssi)
        // Echte Kamera-Kandidatenlisten für Zeit, Blende, ISO & EV explizit nachladen, falls getEvent sie leer ließ
        fetchAvailableExposureCandidates(activeApis)

        val writableSummary = buildList {
            val s = _state.value
            if (s.canSetShutter) add("Zeit")
            if (s.canSetAperture) add("Blende")
            if (s.canSetIso) add("ISO")
            if (s.canSetEv) add("EV")
            if (s.canSetFocusMode) add("Fokus")
            if (s.canSetWhiteBalance) add("WB")
            if (s.canSetDriveMode) add("Antrieb")
            if (s.canSetSelfTimer) add("Timer")
            if (s.canHalfPress) add("AF-HalfPress")
            if (s.canTouchAf) add("TouchAF")
        }.joinToString(", ")
        onLog(
            LogTag.WLAN,
            "Event-API v$eventApiVersion aktiv · Modus: ${_state.value.shootMode.label} (${_state.value.cameraModeLabel}) · WLAN-Steuerung: ${writableSummary.ifBlank { "Basis" }}",
            false,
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
        _state.value = _state.value.copy(
            connected = false,
            isRecording = false,
            recSeconds = 0,
            fps = 0,
            wifiSignalBars = 0,
            wifiRssiDbm = null,
            latencyMs = null,
        )
    }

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
        // Bevorzugt maximale LiveView-Auflösung ("L"), wenn von der Kamera angeboten
        if ("startLiveviewWithSize" in availableApis) {
            val largeUrl = callRpc("startLiveviewWithSize", JSONArray().put("L"))?.optString(0).orEmpty()
            if (largeUrl.startsWith("http")) return largeUrl
        }
        val url = callRpc("startLiveview")?.optString(0).orEmpty()
        if (url.startsWith("http")) return url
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
        val t0 = System.nanoTime()
        val body = JSONObject()
            .put("method", "getAvailableApiList")
            .put("params", JSONArray())
            .put("id", rpcId.getAndIncrement())
            .put("version", "1.0")
            .toString()
            .toRequestBody("application/json".toMediaType())
        rpcClient.newCall(Request.Builder().url(url).post(body).build()).execute().use { resp ->
            if (resp.isSuccessful) {
                recordLatencySample((System.nanoTime() - t0) / 1_000_000f)
                url
            } else {
                null
            }
        }
    }.getOrNull()

    private fun recordLatencySample(sampleMs: Float) {
        val clamped = sampleMs.coerceIn(1f, 999f)
        smoothedLatencyMs = if (smoothedLatencyMs < 0f) {
            clamped
        } else {
            smoothedLatencyMs * 0.65f + clamped * 0.35f
        }
    }

    private fun callServiceRpcFull(
        serviceUrl: String,
        method: String,
        params: JSONArray = JSONArray(),
        client: OkHttpClient = rpcClient,
        measureLatency: Boolean = false,
        version: String = "1.0",
    ): JSONObject? = synchronized(rpcLock) {
        if (serviceUrl.isBlank()) return null
        runCatching {
            val t0 = if (measureLatency) System.nanoTime() else 0L
            val payload = JSONObject()
                .put("method", method)
                .put("params", params)
                .put("id", rpcId.getAndIncrement())
                .put("version", version)
                .toString()
                .toRequestBody("application/json".toMediaType())

            client.newCall(Request.Builder().url(serviceUrl).post(payload).build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (measureLatency && resp.isSuccessful) {
                    recordLatencySample((System.nanoTime() - t0) / 1_000_000f)
                }
                if (raw.isBlank()) null else JSONObject(raw)
            }
        }.getOrNull()
    }

    private fun callRpcFull(
        method: String,
        params: JSONArray = JSONArray(),
        client: OkHttpClient = rpcClient,
        measureLatency: Boolean = false,
        version: String = "1.0",
    ): JSONObject? = callServiceRpcFull(endpointUrl, method, params, client, measureLatency, version)

    private fun callRpc(
        method: String,
        params: JSONArray = JSONArray(),
        measureLatency: Boolean = false,
        version: String = "1.0",
    ): JSONArray? {
        return callRpcFull(method, params, rpcClient, measureLatency, version)?.optJSONArray("result")
    }

    private fun refreshAvailableApisInternal(client: OkHttpClient = rpcClient): Set<String> {
        val apiList = callRpcFull("getAvailableApiList", JSONArray(), client)
            ?.optJSONArray("result")
            ?.optJSONArray(0)
        if (apiList == null) return availableApis
        val parsed = buildSet {
            for (i in 0 until apiList.length()) {
                val name = apiList.optString(i)
                if (name.isNotBlank()) add(name)
            }
        }
        if (parsed.isNotEmpty()) {
            availableApis = parsed
            _state.value = applyAvailableApis(_state.value, parsed, explicitShootMode = null)
        }
        return parsed
    }

    private fun negotiateEventApiVersion(signalBars: Int, rssiDbm: Int?) {
        val versions = listOf("1.3", "1.2", "1.1", "1.0")
        for (ver in versions) {
            val resp = callRpcFull(
                method = "getEvent",
                params = JSONArray().put(false),
                client = rpcClient,
                measureLatency = true,
                version = ver,
            )
            val resultArr = resp?.optJSONArray("result")
            if (resp != null && !resp.has("error") && resultArr != null) {
                eventApiVersion = ver
                val lat = if (smoothedLatencyMs > 0f) smoothedLatencyMs.roundToInt() else _state.value.latencyMs
                parseSonyEventArray(resultArr, signalBars, rssiDbm, lat)
                return
            }
        }
        eventApiVersion = "1.0"
    }

    private fun applyAvailableApis(
        base: CameraState,
        apis: Set<String>,
        explicitShootMode: ShootMode?,
    ): CameraState {
        if (apis.isEmpty()) return base
        val hasStillApi = "actTakePicture" in apis || "startContShooting" in apis
        val hasMovieApi = "startMovieRec" in apis
        val inferredShoot = when {
            explicitShootMode != null -> explicitShootMode
            hasMovieApi && !hasStillApi -> ShootMode.MOVIE
            hasStillApi && !hasMovieApi -> ShootMode.STILL
            else -> base.shootMode
        }
        val modeLabel = when {
            inferredShoot == ShootMode.MOVIE && base.cameraModeLabel != "S&Q" -> "Video"
            inferredShoot == ShootMode.STILL && base.cameraModeLabel == "Video" -> base.exposureMode.code
            else -> base.cameraModeLabel
        }
        return base.copy(
            shootMode = inferredShoot,
            cameraModeLabel = modeLabel,
            wifiCapabilitiesKnown = true,
            shootModeSupported = "setShootMode" in apis,
            meteringSupported = "setExposureMeteringMode" in apis || "setMeteringMode" in apis,
            canSetFocusMode = "setFocusMode" in apis,
            canSetWhiteBalance = "setWhiteBalance" in apis,
            canSetDriveMode = "setContShootingMode" in apis,
            canSetSelfTimer = "setSelfTimer" in apis,
            canHalfPress = "actHalfPressShutter" in apis,
            canTouchAf = "setTouchAFPosition" in apis,
            canSetShutter = "setShutterSpeed" in apis,
            canSetAperture = "setFNumber" in apis,
            canSetIso = "setIsoSpeedRate" in apis,
            canSetEv = "setExposureCompensation" in apis,
        )
    }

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
                        delay((450L * consecutiveFailures).coerceAtMost(1800L))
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
                            } else if (payloadType == 0x02) {
                                // Sony LiveView Frame Info (Fokuspunkte, Augen-/Gesichtserkennung & Tracking-Rahmen)
                                val parsedFrames = parseSonyFrameInfoPayload(payloadHeader, reusableJpegBuffer, jpegSize)
                                if (parsedFrames != _state.value.cameraFocusFrames) {
                                    _state.value = _state.value.copy(cameraFocusFrames = parsedFrames)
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
                currentUrl = ""
                delay(if (consecutiveFailures <= 2) 280L else (consecutiveFailures * 320L).coerceAtMost(1600L))
            }
        }
    }

    private fun startEventPolling() {
        eventJob?.cancel()
        eventJob = scope.launch {
            while (isActive && shouldStayConnected) {
                // Während des Auslösens kurz pausieren, damit der Kamera-Daemon 100% Priorität für actTakePicture hat!
                val nowMs = System.currentTimeMillis()
                if (shutterInFlight.get() || nowMs < pauseEventPollingUntilMs.get()) {
                    delay(120L)
                    continue
                }
                val res = callRpc(
                    method = "getEvent",
                    params = JSONArray().put(false),
                    measureLatency = true,
                    version = eventApiVersion,
                )
                val (bars, rssi) = wifiBinder.readWifiSignal()
                val lat = if (smoothedLatencyMs > 0f) smoothedLatencyMs.roundToInt() else _state.value.latencyMs
                if (res != null) {
                    parseSonyEventArray(res, bars, rssi, lat)
                } else {
                    _state.value = _state.value.copy(
                        wifiSignalBars = bars,
                        wifiRssiDbm = rssi,
                        latencyMs = lat,
                    )
                }
                delay(620L)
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

    private fun formatEvFromStepIndex(index: Int, divisor: Float): String {
        val evFloat = index / divisor.coerceAtLeast(1f)
        return when {
            evFloat > 0.05f -> String.format(java.util.Locale.US, "+%.1f", evFloat)
            evFloat < -0.05f -> String.format(java.util.Locale.US, "%.1f", evFloat)
            else -> "0.0"
        }
    }

    private fun buildEvCandidates(minIdx: Int, maxIdx: Int, stepIdxDef: Int): List<String> {
        val divisor = if (stepIdxDef == 2) 2f else 3f
        evStepDivisor = divisor
        if (maxIdx <= minIdx || maxIdx - minIdx > 40) return emptyList()
        return (minIdx..maxIdx).map { formatEvFromStepIndex(it, divisor) }.distinct()
    }

    private fun fetchAvailableExposureCandidates(apis: Set<String>) {
        var cur = _state.value
        if ("getAvailableShutterSpeed" in apis || apis.isEmpty()) {
            val res = callRpc("getAvailableShutterSpeed")
            val curVal = res?.optString(0).orEmpty()
            val cands = res?.optJSONArray(1).toStringList(emptyList())
            if (cands.isNotEmpty()) {
                cur = cur.copy(
                    shutterSpeed = curVal.ifBlank { cur.shutterSpeed },
                    shutterCandidates = cands,
                    canSetShutter = true,
                )
            }
        }
        if ("getAvailableFNumber" in apis || apis.isEmpty()) {
            val res = callRpc("getAvailableFNumber")
            val curVal = res?.optString(0).orEmpty()
            val cands = res?.optJSONArray(1).toStringList(emptyList())
            if (cands.isNotEmpty()) {
                cur = cur.copy(
                    fNumber = curVal.ifBlank { cur.fNumber },
                    apertureCandidates = cands,
                    canSetAperture = true,
                )
            }
        }
        if ("getAvailableIsoSpeedRate" in apis || apis.isEmpty()) {
            val res = callRpc("getAvailableIsoSpeedRate")
            val curVal = res?.optString(0).orEmpty()
            val cands = res?.optJSONArray(1).toStringList(emptyList())
            if (cands.isNotEmpty()) {
                cur = cur.copy(
                    iso = curVal.ifBlank { cur.iso },
                    isoCandidates = cands,
                    canSetIso = true,
                )
            }
        }
        if ("getAvailableExposureCompensation" in apis || apis.isEmpty()) {
            val res = callRpc("getAvailableExposureCompensation")
            if (res != null && res.length() >= 4) {
                val curIdx = res.optInt(0, 0)
                val maxIdx = res.optInt(1, 0)
                val minIdx = res.optInt(2, 0)
                val stepDef = res.optInt(3, 1)
                val cands = buildEvCandidates(minIdx, maxIdx, stepDef)
                if (cands.isNotEmpty()) {
                    cur = cur.copy(
                        ev = formatEvFromStepIndex(curIdx, evStepDivisor),
                        evCandidates = cands,
                        canSetEv = true,
                    )
                }
            }
        }
        _state.value = cur
    }

    private fun scheduleCoalescedRpc(key: String, method: String, paramsBuilder: () -> JSONArray) {
        lockParam(key)
        pendingParamJobs[key]?.cancel()
        pendingParamJobs[key] = scope.launch {
            delay(85L)
            val params = paramsBuilder()
            val resp = callRpcFull(method, params)
            if (resp == null || resp.has("error")) {
                paramLockUntilMs.remove(key)
                val errArr = resp?.optJSONArray("error")
                val errDetail = if (errArr != null) "${errArr.optInt(0)} ${errArr.optString(1)}" else "keine Antwort"
                logSink(LogTag.WLAN, "$method($params) von Kamera abgelehnt: $errDetail", false)
            } else {
                lockParam(key, 1200L)
            }
        }
    }

    /**
     * Mappt alle Sony ILCE-6600 Moduswahlrad-Antworten aus ScalarWebAPI
     * (M, A, S, P, Intelligent Auto, Superior Auto, Scene Selection, Sweep Panorama, Movie, S&Q).
     */
    private fun mapSonyExposureMode(raw: String): Pair<ExposureMode, String> {
        val clean = raw.trim()
        val lower = clean.lowercase()
        return when {
            lower == "m" || lower == "manual" || lower.contains("movie m") -> ExposureMode.M to "M"
            lower == "a" || lower == "aperture" || lower.contains("movie a") -> ExposureMode.A to "A"
            lower == "s" || lower == "shutter" || lower.contains("movie s") -> ExposureMode.S to "S"
            lower == "p" || lower == "program auto" || lower.contains("movie p") -> ExposureMode.P to "P"
            lower.contains("superior") -> ExposureMode.P to "iAuto+"
            lower.contains("intelligent") || lower.contains("auto") -> ExposureMode.P to "AUTO"
            lower.contains("scene") || lower.contains("scn") -> ExposureMode.P to "SCN"
            lower.contains("panorama") -> ExposureMode.P to "PANO"
            lower.contains("slow") || lower.contains("s&q") -> ExposureMode.P to "S&Q"
            lower.contains("movie") -> ExposureMode.P to "Video"
            clean.isNotBlank() -> ExposureMode.P to clean.take(6).uppercase()
            else -> _state.value.exposureMode to _state.value.cameraModeLabel
        }
    }

    private fun parseSonyEventArray(events: JSONArray, signalBars: Int, rssiDbm: Int?, latencyMs: Int?) {
        var cur = _state.value.copy(
            wifiSignalBars = if (curConnected(signalBars)) signalBars.coerceAtLeast(1) else 0,
            wifiRssiDbm = rssiDbm,
            latencyMs = latencyMs,
        )
        var explicitShootMode: ShootMode? = null
        var latestRawExposureMode = ""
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
                    val rawMode = obj.optString("currentExposureMode")
                    if (rawMode.isNotBlank()) {
                        latestRawExposureMode = rawMode
                        val (mappedEnum, displayLabel) = mapSonyExposureMode(rawMode)
                        val lower = rawMode.lowercase()
                        val isMovieExp = lower.contains("movie") || lower.contains("s&q") || lower.contains("slow")
                        val inferredShoot = when {
                            explicitShootMode != null -> explicitShootMode!!
                            isMovieExp -> ShootMode.MOVIE
                            else -> ShootMode.STILL
                        }
                        val resolvedLabel = when {
                            inferredShoot == ShootMode.MOVIE && displayLabel != "S&Q" -> "Video"
                            else -> displayLabel
                        }
                        cur = cur.copy(
                            exposureMode = mappedEnum,
                            cameraModeLabel = resolvedLabel,
                            shootMode = inferredShoot,
                        )
                    }
                }
                "shootMode" -> {
                    val sm = obj.optString("currentShootMode").lowercase()
                    if (sm.contains("movie") || sm.contains("video")) {
                        explicitShootMode = ShootMode.MOVIE
                        val modeLabel = if (cur.cameraModeLabel == "S&Q") "S&Q" else "Video"
                        cur = cur.copy(shootMode = ShootMode.MOVIE, cameraModeLabel = modeLabel)
                    } else if (sm == "still" || sm.contains("interval")) {
                        explicitShootMode = ShootMode.STILL
                        val restoredLabel = if (latestRawExposureMode.isNotBlank()) {
                            mapSonyExposureMode(latestRawExposureMode).second
                        } else if (cur.cameraModeLabel == "Video") {
                            cur.exposureMode.code
                        } else {
                            cur.cameraModeLabel
                        }
                        cur = cur.copy(shootMode = ShootMode.STILL, cameraModeLabel = restoredLabel)
                    }
                }
                "exposureCompensation" -> {
                    val stepDef = obj.optInt("stepIndexOfExposureCompensation", if (evStepDivisor == 2f) 2 else 1)
                    val maxIdx = obj.optInt("maxExposureCompensation", 0)
                    val minIdx = obj.optInt("minExposureCompensation", 0)
                    val evCands = buildEvCandidates(minIdx, maxIdx, stepDef)
                    if (!isParamLocked("ev")) {
                        val idx = obj.optInt("currentExposureCompensation", 0)
                        cur = cur.copy(
                            ev = formatEvFromStepIndex(idx, evStepDivisor),
                            evCandidates = if (evCands.isNotEmpty()) evCands else cur.evCandidates,
                        )
                    } else if (evCands.isNotEmpty()) {
                        cur = cur.copy(evCandidates = evCands)
                    }
                }
                "focusMode" -> {
                    val fm = obj.optString("currentFocusMode")
                    val candArr = obj.optJSONArray("focusModeCandidates")
                    val mappedCands = buildList {
                        if (candArr != null) {
                            for (j in 0 until candArr.length()) {
                                val code = candArr.optString(j)
                                FocusMode.entries.firstOrNull { it.code.equals(code, true) }?.let { add(it) }
                            }
                        }
                    }
                    val mappedMode = FocusMode.entries.firstOrNull { it.code.equals(fm, true) }
                    cur = cur.copy(
                        focusMode = mappedMode ?: cur.focusMode,
                        focusModeCandidates = if (mappedCands.isNotEmpty()) mappedCands else cur.focusModeCandidates,
                    )
                }
                "focusStatus" -> {
                    val fs = obj.optString("focusStatus").lowercase()
                    val mapped = when {
                        fs == "focused" -> FocusLockStatus.FOCUSED
                        fs.contains("focusing") && !fs.contains("not") -> FocusLockStatus.FOCUSING
                        fs.contains("fail") -> FocusLockStatus.FAILED
                        else -> FocusLockStatus.IDLE
                    }
                    cur = cur.copy(focusStatus = mapped)
                }
                "touchAFPosition" -> {
                    val isSet = obj.optBoolean("currentSet", false)
                    val coords = obj.optJSONArray("currentTouchCoordinates")
                    if (isSet && coords != null && coords.length() >= 2) {
                        val xNorm = (coords.optDouble(0, 50.0) / 100.0).toFloat().coerceIn(0f, 1f)
                        val yNorm = (coords.optDouble(1, 50.0) / 100.0).toFloat().coerceIn(0f, 1f)
                        val existing = cur.touchAf
                        if (existing == null || kotlin.math.abs(existing.x - xNorm) > 0.01f || kotlin.math.abs(existing.y - yNorm) > 0.01f) {
                            cur = cur.copy(
                                touchAf = TouchAfPoint(
                                    x = xNorm,
                                    y = yNorm,
                                    locked = cur.focusStatus == FocusLockStatus.FOCUSED,
                                )
                            )
                        }
                    }
                }
                "whiteBalance" -> {
                    val wb = obj.optString("currentWhiteBalanceMode")
                    if (wb.isNotBlank() && !isParamLocked("wb")) {
                        cur = cur.copy(whiteBalance = wb)
                    }
                }
                "contShootingMode" -> {
                    val mode = obj.optString("contShootingMode")
                    val cands = obj.optJSONArray("candidate").toStringList(cur.driveModeCandidates)
                    if (mode.isNotBlank() && !isParamLocked("drive")) {
                        cur = cur.copy(driveMode = mode, driveModeCandidates = cands)
                    } else if (cands.isNotEmpty()) {
                        cur = cur.copy(driveModeCandidates = cands)
                    }
                }
                "selfTimer" -> {
                    val sec = obj.optInt("currentSelfTimer", cur.selfTimerSec)
                    val candArr = obj.optJSONArray("selfTimerCandidates")
                    val cands = buildList {
                        if (candArr != null) {
                            for (j in 0 until candArr.length()) add(candArr.optInt(j))
                        }
                    }
                    cur = cur.copy(
                        selfTimerSec = if (isParamLocked("timer")) cur.selfTimerSec else sec,
                        selfTimerCandidates = if (cands.isNotEmpty()) cands else cur.selfTimerCandidates,
                    )
                }
                "availableApiList" -> {
                    val names = obj.optJSONArray("names")
                    if (names != null) {
                        val updated = buildSet {
                            for (j in 0 until names.length()) {
                                val apiName = names.optString(j)
                                if (apiName.isNotBlank()) add(apiName)
                            }
                        }
                        if (updated.isNotEmpty()) {
                            availableApis = updated
                            cur = applyAvailableApis(cur, updated, explicitShootMode)
                        }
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
                    if (st.isNotBlank()) {
                        lastCameraStatus = st
                        cur = cur.copy(cameraStatusRaw = st)
                    }
                    when {
                        st.equals("MovieRecording", ignoreCase = true) -> {
                            // Echte Kamera-Bestätigung! Timer nur beim Übergang starten, niemals neu zurücksetzen!
                            val wasRecording = cur.recordingState == RecordingState.RECORDING
                            cur = cur.copy(
                                isRecording = true,
                                recordingState = RecordingState.RECORDING,
                                recSeconds = if (wasRecording) cur.recSeconds else 0,
                            )
                            syncRecTimer(true)
                        }
                        st.equals("MovieWaitRecStart", ignoreCase = true) -> {
                            // Kamera bereitet Aufnahme vor -> Zustand halten, NICHT zurücksetzen!
                            cur = cur.copy(recordingState = RecordingState.STARTING)
                        }
                        st.equals("MovieWaitRecStop", ignoreCase = true) -> {
                            cur = cur.copy(recordingState = RecordingState.STOPPING)
                        }
                        st.isNotBlank() && !recTransitionInFlight.get() -> {
                            // Sicher nicht in Aufnahme (IDLE / StillCapturing / etc.)
                            cur = cur.copy(
                                isRecording = false,
                                recordingState = RecordingState.IDLE,
                                recSeconds = 0,
                            )
                            syncRecTimer(false)
                        }
                    }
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

    /**
     * Dekodiert Sony LiveView Payload Type 0x02 (Frame Info) gemäß Camera Remote API Spezifikation:
     * Payload-Header Bytes 10..11 = Frame Count, Bytes 12..13 = Frame Data Size (i.d.R. 16 Bytes pro Rahmen).
     * Koordinaten liegen im Bereich 0..10000 (relativ zum LiveView-Bild).
     */
    private fun parseSonyFrameInfoPayload(
        header: ByteArray,
        payload: ByteArray,
        payloadSize: Int,
    ): List<CameraFocusFrame> {
        if (header.size < 14 || payloadSize <= 0) return emptyList()
        val frameCount = ((header[10].toInt() and 0xFF) shl 8) or (header[11].toInt() and 0xFF)
        val frameDataSize = (((header[12].toInt() and 0xFF) shl 8) or (header[13].toInt() and 0xFF)).coerceAtLeast(16)
        if (frameCount <= 0 || frameCount > 32) return emptyList()

        val result = ArrayList<CameraFocusFrame>(frameCount)
        for (i in 0 until frameCount) {
            val off = i * frameDataSize
            if (off + 10 > payloadSize || off + 10 > payload.size) break
            val lx = (((payload[off].toInt() and 0xFF) shl 8) or (payload[off + 1].toInt() and 0xFF)) / 10000f
            val ty = (((payload[off + 2].toInt() and 0xFF) shl 8) or (payload[off + 3].toInt() and 0xFF)) / 10000f
            val rx = (((payload[off + 4].toInt() and 0xFF) shl 8) or (payload[off + 5].toInt() and 0xFF)) / 10000f
            val by = (((payload[off + 6].toInt() and 0xFF) shl 8) or (payload[off + 7].toInt() and 0xFF)) / 10000f
            if (rx <= lx || by <= ty) continue

            val categoryByte = payload[off + 8].toInt() and 0xFF
            val statusByte = payload[off + 9].toInt() and 0xFF

            val category = when (categoryByte) {
                0x01 -> FocusFrameCategory.CONTRAST_AF
                0x02 -> FocusFrameCategory.PHASE_AF
                0x04 -> FocusFrameCategory.FACE
                0x05 -> FocusFrameCategory.TRACKING
                else -> FocusFrameCategory.PHASE_AF
            }
            val state = when (statusByte) {
                0x02 -> FocusFrameState.MAIN
                0x03 -> FocusFrameState.FOCUSED
                0x04 -> FocusFrameState.SELECTED
                else -> FocusFrameState.NORMAL
            }
            result.add(
                CameraFocusFrame(
                    left = lx.coerceIn(0f, 1f),
                    top = ty.coerceIn(0f, 1f),
                    right = rx.coerceIn(0f, 1f),
                    bottom = by.coerceIn(0f, 1f),
                    category = category,
                    status = state,
                )
            )
        }
        return result
    }

    private fun curConnected(signalBars: Int): Boolean = shouldStayConnected && signalBars >= 0

    private fun downloadPostviewAsync(url: String, snapshot: CameraState) {
        val now = System.currentTimeMillis()
        val prev = recentDownloadedUrls.putIfAbsent(url, now)
        if (prev != null && now - prev < 15_000L) return
        recentDownloadedUrls.entries.removeIf { now - it.value > 30_000L }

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
                    logSink(LogTag.WLAN, "Foto geladen (${bytes.size / 1024} KB · ${postviewQuality.label}).", false)
                    _captureEvents.tryEmit(CaptureEvent.PhotoReady(cached))
                }
            }.onFailure { err ->
                logSink(LogTag.WLAN, "Foto-Download fehlgeschlagen: ${err.message}", true)
                _captureEvents.tryEmit(CaptureEvent.CaptureError("Foto-Transfer fehlgeschlagen"))
            }

            delay(280L)
            if (shouldStayConnected && System.currentTimeMillis() - lastFrameMs.get() > 1300L) {
                ensureStreamAlive()
            }
        }
    }

    override suspend fun setShootMode(mode: ShootMode): Boolean = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(shootMode = mode)
        val resp = callRpcFull("setShootMode", JSONArray().put(mode.sonyCode))
        val ok = resp != null && !resp.has("error")
        if (ok) {
            logSink(LogTag.WLAN, "Aufnahmemodus auf ${mode.label} gewechselt.", false)
        }
        ok
    }

    override suspend fun setExposureMode(mode: ExposureMode) {
        _state.value = _state.value.copy(exposureMode = mode, cameraModeLabel = mode.code)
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
        val idx = ((value.replace("+", "").toFloatOrNull() ?: 0f) * evStepDivisor).roundToInt()
        scheduleCoalescedRpc("ev", "setExposureCompensation") { JSONArray().put(idx) }
    }

    override suspend fun setFocusMode(mode: FocusMode) {
        _state.value = _state.value.copy(focusMode = mode)
        withContext(Dispatchers.IO) {
            val resp = callRpcFull("setFocusMode", JSONArray().put(mode.code))
            if (resp != null && !resp.has("error")) {
                logSink(LogTag.WLAN, "Fokusmodus auf ${mode.code} gesetzt.", false)
            }
        }
    }

    override suspend fun setWhiteBalance(mode: String) {
        lockParam("wb", 1600L)
        _state.value = _state.value.copy(whiteBalance = mode)
        withContext(Dispatchers.IO) {
            // Sony ScalarWebAPI: setWhiteBalance([mode, false, -1])
            val params = JSONArray().put(mode).put(false).put(-1)
            val resp = callRpcFull("setWhiteBalance", params)
            if (resp != null && !resp.has("error")) {
                logSink(LogTag.WLAN, "Weißabgleich auf $mode gesetzt.", false)
            }
        }
    }

    override suspend fun setDriveMode(mode: String) {
        lockParam("drive", 1600L)
        _state.value = _state.value.copy(driveMode = mode)
        withContext(Dispatchers.IO) {
            val obj = JSONObject().put("contShootingMode", mode)
            val resp = callRpcFull("setContShootingMode", JSONArray().put(obj))
            if (resp != null && !resp.has("error")) {
                logSink(LogTag.WLAN, "Auslösemodus auf $mode gesetzt.", false)
            }
        }
    }

    override suspend fun setSelfTimer(seconds: Int) {
        lockParam("timer", 1600L)
        _state.value = _state.value.copy(selfTimerSec = seconds)
        withContext(Dispatchers.IO) {
            val resp = callRpcFull("setSelfTimer", JSONArray().put(seconds))
            if (resp != null && !resp.has("error")) {
                logSink(LogTag.WLAN, "Selbstauslöser: ${if (seconds == 0) "Aus" else "${seconds}s"}.", false)
            }
        }
    }

    override suspend fun setMeteringMode(mode: MeteringMode): Boolean = withContext(Dispatchers.IO) {
        val method = when {
            "setExposureMeteringMode" in availableApis -> "setExposureMeteringMode"
            "setMeteringMode" in availableApis -> "setMeteringMode"
            else -> null
        }
        if (method == null) {
            logSink(LogTag.WLAN, "Messmodus wird von ILCE-6600 über WLAN nicht freigegeben – bitte direkt an der Kamera umstellen.", false)
            return@withContext false
        }
        val resp = callRpcFull(method, JSONArray().put(mode.sonyCode))
        val ok = resp != null && !resp.has("error")
        if (ok) {
            _state.value = _state.value.copy(meteringMode = mode)
            logSink(LogTag.WLAN, "Messmodus auf ${mode.label} gesetzt.", false)
        }
        ok
    }

    override suspend fun setTouchAf(normX: Float, normY: Float) {
        _state.value = _state.value.copy(
            touchAf = TouchAfPoint(normX, normY, locked = false),
            focusStatus = FocusLockStatus.FOCUSING,
        )
        withContext(Dispatchers.IO) {
            val resp = callRpcFull("setTouchAFPosition", JSONArray().put(normX * 100.0).put(normY * 100.0))
            val resultArr = resp?.optJSONArray("result")
            val afResult = resultArr?.optJSONObject(1)?.optBoolean("AFResult", true) ?: true
            _state.value = _state.value.copy(
                touchAf = TouchAfPoint(normX, normY, locked = afResult),
                focusStatus = if (afResult) FocusLockStatus.FOCUSED else FocusLockStatus.FAILED,
            )
        }
    }

    override suspend fun setHalfPress(active: Boolean) {
        _state.value = _state.value.copy(halfPressActive = active)
        withContext(Dispatchers.IO) {
            callRpc(if (active) "actHalfPressShutter" else "cancelHalfPressShutter")
        }
    }

    /**
     * Dedizierter AF-Auslöser ("Auslöser antippen"):
     * Nutzt shutterInFlight-Sperre gegen Kollisionen mit dem Foto-Auslöser, löst actHalfPressShutter
     * aus (oder Touch-AF-Fallback), pollt getEvent (v1.3/1.2) auf focusStatus und wartet nach
     * cancelHalfPressShutter sauber ab, damit direktes anschließendes Auslösen sofort klappt!
     */
    override suspend fun triggerRefocus(): Boolean = withContext(Dispatchers.IO) {
        if (!shutterInFlight.compareAndSet(false, true)) return@withContext false
        pauseEventPollingUntilMs.set(System.currentTimeMillis() + 1800L)
        var halfPressHeld = false
        var locked = false

        try {
            if (_state.value.halfPressActive) {
                callRpcFull("cancelHalfPressShutter", JSONArray(), captureClient)
                _state.value = _state.value.copy(halfPressActive = false)
                delay(140L)
            }

            _state.value = _state.value.copy(
                halfPressActive = true,
                focusStatus = FocusLockStatus.FOCUSING,
            )

            val tryHalfPress = availableApis.isEmpty() || "actHalfPressShutter" in availableApis
            var halfPressOk = false
            if (tryHalfPress) {
                val resp = callRpcFull("actHalfPressShutter", JSONArray(), captureClient)
                if (resp != null && !resp.has("error")) {
                    halfPressHeld = true
                    halfPressOk = true
                    // Bis zu ~1.05s aktiv auf Fokus-Bestätigung via getEvent (v1.3/1.2) warten
                    for (attempt in 0 until 11) {
                        delay(95L)
                        pollQuickCameraEvent()
                        when (_state.value.focusStatus) {
                            FocusLockStatus.FOCUSED -> {
                                locked = true
                                break
                            }
                            FocusLockStatus.FAILED -> break
                            else -> Unit
                        }
                    }
                    if (locked) {
                        delay(160L)
                    }
                }
            }

            // Fallback über setTouchAFPosition falls HalfPress nicht verfügbar oder abgelehnt wurde
            if (!halfPressOk && (availableApis.isEmpty() || "setTouchAFPosition" in availableApis)) {
                val pt = _state.value.touchAf
                val tx = (pt?.x ?: 0.5f).coerceIn(0.05f, 0.95f)
                val ty = (pt?.y ?: 0.5f).coerceIn(0.05f, 0.95f)
                val touchResp = callRpcFull("setTouchAFPosition", JSONArray().put(tx * 100.0).put(ty * 100.0), captureClient)
                val resultArr = touchResp?.optJSONArray("result")
                if (touchResp != null && !touchResp.has("error") && resultArr != null) {
                    val afResult = resultArr.optJSONObject(1)?.optBoolean("AFResult", true) ?: true
                    locked = afResult
                    _state.value = _state.value.copy(
                        touchAf = TouchAfPoint(tx, ty, locked = afResult),
                        focusStatus = if (afResult) FocusLockStatus.FOCUSED else FocusLockStatus.FAILED,
                    )
                }
            }

            if (!locked && _state.value.focusStatus == FocusLockStatus.FOCUSING) {
                _state.value = _state.value.copy(focusStatus = FocusLockStatus.FAILED)
            }
            logSink(
                LogTag.WLAN,
                if (locked) "AF scharfgestellt (Auslöser angetippt)."
                else "AF konnte nicht scharfstellen (Status=${_state.value.focusStatus.name}).",
                !locked,
            )
            locked
        } finally {
            if (halfPressHeld || _state.value.halfPressActive) {
                callRpcFull("cancelHalfPressShutter", JSONArray(), captureClient)
                _state.value = _state.value.copy(halfPressActive = false)
                // Kurze Beruhigungszeit, damit direkter Klick auf Auslöser keinen Fehler 1 bekommt!
                delay(180L)
            }
            shutterInFlight.set(false)
            pauseEventPollingUntilMs.set(System.currentTimeMillis() + 180L)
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

    /**
     * Kamera-bestätigte Videoaufnahme:
     * Kein falsches Timer-Zurücksetzen mehr – AlphaView prüft über getEvent(cameraStatus == "MovieRecording"),
     * ob die ILCE-6600 die Aufnahme tatsächlich gestartet bzw. gestoppt hat!
     */
    override suspend fun toggleMovieRec() {
        withContext(Dispatchers.IO) {
            if (!recTransitionInFlight.compareAndSet(false, true)) return@withContext
            pauseEventPollingUntilMs.set(System.currentTimeMillis() + 4200L)
            val wantRecord = _state.value.recordingState != RecordingState.RECORDING &&
                !lastCameraStatus.equals("MovieRecording", ignoreCase = true)

            try {
                if (wantRecord) {
                    _state.value = _state.value.copy(
                        recordingState = RecordingState.STARTING,
                        recSeconds = 0,
                    )
                    val resp = callRpcFull("startMovieRec", JSONArray(), captureClient)
                    if (resp == null || resp.has("error")) {
                        val errMsg = resp?.optJSONArray("error")?.optString(1).orEmpty()
                        logSink(LogTag.WLAN, "Video-REC Start abgelehnt: ${errMsg.ifBlank { "nicht bereit" }}", true)
                        _state.value = _state.value.copy(
                            isRecording = false,
                            recordingState = RecordingState.IDLE,
                            recSeconds = 0,
                        )
                        syncRecTimer(false)
                        _captureEvents.tryEmit(
                            CaptureEvent.CaptureError("Aufnahme nicht gestartet – Kamera-Modus / SD-Karte prüfen")
                        )
                        return@withContext
                    }

                    // Aktiv bis zu ~3.4s per getEvent prüfen, ob die ILCE-6600 wirklich "MovieRecording" meldet!
                    var confirmed = false
                    for (attempt in 0 until 14) {
                        delay(240L)
                        pollQuickCameraEvent()
                        if (lastCameraStatus.equals("MovieRecording", ignoreCase = true)) {
                            confirmed = true
                            break
                        }
                    }

                    if (confirmed) {
                        _state.value = _state.value.copy(
                            isRecording = true,
                            recordingState = RecordingState.RECORDING,
                            recSeconds = 0,
                        )
                        syncRecTimer(true)
                        logSink(LogTag.WLAN, "Videoaufnahme von ILCE-6600 bestätigt (MovieRecording).", false)
                    } else {
                        logSink(LogTag.WLAN, "Videoaufnahme nicht bestätigt (Status: $lastCameraStatus).", true)
                        _state.value = _state.value.copy(
                            isRecording = false,
                            recordingState = RecordingState.IDLE,
                            recSeconds = 0,
                        )
                        syncRecTimer(false)
                        _captureEvents.tryEmit(
                            CaptureEvent.CaptureError("Kamera hat Aufnahme nicht bestätigt (Status: $lastCameraStatus)")
                        )
                    }
                } else {
                    _state.value = _state.value.copy(recordingState = RecordingState.STOPPING)
                    val resp = callRpcFull("stopMovieRec", JSONArray(), captureClient)
                    if (resp == null || resp.has("error")) {
                        val errMsg = resp?.optJSONArray("error")?.optString(1).orEmpty()
                        logSink(LogTag.WLAN, "Video-REC Stop Antwort: ${errMsg.ifBlank { "unbekannt" }}", true)
                    }
                    for (attempt in 0 until 12) {
                        delay(220L)
                        pollQuickCameraEvent()
                        if (!lastCameraStatus.equals("MovieRecording", ignoreCase = true) &&
                            !lastCameraStatus.equals("MovieWaitRecStop", ignoreCase = true)
                        ) {
                            break
                        }
                    }
                    _state.value = _state.value.copy(
                        isRecording = false,
                        recordingState = RecordingState.IDLE,
                        recSeconds = 0,
                    )
                    syncRecTimer(false)
                    logSink(LogTag.WLAN, "Videoaufnahme sauber gestoppt (Status: $lastCameraStatus).", false)
                }
            } finally {
                recTransitionInFlight.set(false)
                pauseEventPollingUntilMs.set(System.currentTimeMillis() + 200L)
            }
        }
    }

    private fun pollQuickCameraEvent() {
        val evRes = callRpcFull(
            method = "getEvent",
            params = JSONArray().put(false),
            client = captureClient,
            version = eventApiVersion,
        )?.optJSONArray("result")
        if (evRes != null) {
            val (bars, rssi) = wifiBinder.readWifiSignal()
            val lat = if (smoothedLatencyMs > 0f) smoothedLatencyMs.roundToInt() else _state.value.latencyMs
            parseSonyEventArray(evRes, bars, rssi, lat)
        }
    }

    private suspend fun waitUntilCameraIdle(maxWaitMs: Long = 1100L): Boolean {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            pollQuickCameraEvent()
            if (lastCameraStatus.equals("IDLE", ignoreCase = true)) return true
            if (lastCameraStatus.equals("MovieRecording", ignoreCase = true)) return false
            delay(120L)
        }
        return lastCameraStatus.equals("IDLE", ignoreCase = true)
    }

    private fun handleAwaitTakePicture(): Boolean {
        repeat(4) {
            val awaited = callRpcFull("awaitTakePicture", JSONArray(), captureClient)
            val url = awaited?.optJSONArray("result")?.optJSONArray(0)?.optString(0).orEmpty()
            if (url.startsWith("http")) {
                downloadPostviewAsync(url, _state.value)
                return true
            }
            val awaitErr = awaited?.optJSONArray("error")?.optInt(0, 0) ?: 0
            if (awaitErr != 40403) return false
        }
        return false
    }

    private suspend fun triggerContinuousSingleShot(): Boolean {
        val startResp = callRpcFull("startContShooting", JSONArray(), captureClient)
        if (startResp == null || startResp.has("error")) return false
        delay(220L)
        callRpcFull("stopContShooting", JSONArray(), captureClient)
        delay(220L)
        pollQuickCameraEvent()
        logSink(LogTag.WLAN, "Serienbild-Auslöser (startContShooting) ausgelöst.", false)
        return true
    }

    /**
     * Zuverlässiger, nicht-hängender Sony ILCE-6600 Foto-Auslöser:
     * 1. Serialisiert RPCs über rpcLock (kein Kollidieren mit getEvent!) und zeigt shutterBusy im UI.
     * 2. Direkter actTakePicture()-Aufruf (bzw. startContShooting im Serienbildmodus) ohne erzwungenen Half-Press.
     * 3. Bei Fokus-Blockade (40400/40402/1): 1× sauberer AF-Assist, und falls die ILCE-6600 wegen
     *    Fokus-Priorität immer noch sperrt + releasePriorityFallback aktiv ist, kurzer MF-Bypass für genau
     *    dieses Foto mit sofortiger Wiederherstellung des ursprünglichen Fokusmodus!
     */
    override suspend fun actTakePicture() {
        withContext(Dispatchers.IO) {
            if (!shutterInFlight.compareAndSet(false, true)) {
                return@withContext
            }
            pauseEventPollingUntilMs.set(System.currentTimeMillis() + 4500L)
            _state.value = _state.value.copy(shutterBusy = true)
            var halfPressHeld = false
            var temporaryMfOrigin: FocusMode? = null

            try {
                if (lastCameraStatus.equals("MovieRecording", ignoreCase = true) || _state.value.isRecording) {
                    _captureEvents.tryEmit(CaptureEvent.CaptureError("Videoaufnahme läuft – erst stoppen"))
                    return@withContext
                }

                // 1. Falls vorheriger Half-Press aktiv war, sauber lösen + kurze Beruhigungspause
                if (_state.value.halfPressActive) {
                    callRpcFull("cancelHalfPressShutter", JSONArray(), captureClient)
                    _state.value = _state.value.copy(halfPressActive = false)
                    delay(150L)
                }

                // 2. Falls vorheriges Bild noch speichert, kurz auf IDLE warten
                if (!lastCameraStatus.equals("IDLE", ignoreCase = true)) {
                    waitUntilCameraIdle(800L)
                }

                if (availableApis.isEmpty()) {
                    refreshAvailableApisInternal(captureClient)
                }

                // 3. Serienbildmodus oder reiner Videomodus erkennen
                if (availableApis.isNotEmpty() && "actTakePicture" !in availableApis) {
                    if ("startContShooting" in availableApis && triggerContinuousSingleShot()) {
                        return@withContext
                    }
                    if ("startMovieRec" in availableApis) {
                        if ("setShootMode" in availableApis) {
                            val sw = callRpcFull("setShootMode", JSONArray().put("still"), captureClient)
                            if (sw != null && !sw.has("error")) {
                                delay(320L)
                                refreshAvailableApisInternal(captureClient)
                            }
                        }
                        if ("actTakePicture" !in availableApis && "startContShooting" !in availableApis) {
                            logSink(
                                LogTag.WLAN,
                                "Foto blockiert: Kamera steht im Videomodus (actTakePicture nicht in availableApiList).",
                                true,
                            )
                            _captureEvents.tryEmit(
                                CaptureEvent.CaptureError("Kamera steht auf Video – für Foto am Wahlrad umstellen")
                            )
                            return@withContext
                        }
                    }
                }

                // 4. STUFE 1: Direkter Auslöser
                var resp = callRpcFull("actTakePicture", JSONArray(), captureClient)
                var url = resp?.optJSONArray("result")?.optJSONArray(0)?.optString(0).orEmpty()
                if (url.startsWith("http")) {
                    downloadPostviewAsync(url, _state.value)
                    return@withContext
                }

                var errCode = resp?.optJSONArray("error")?.optInt(0, 0) ?: -1
                var errText = resp?.optJSONArray("error")?.optString(1).orEmpty()
                if (errCode == 40403 && handleAwaitTakePicture()) {
                    return@withContext
                }

                // 5. STUFE 2: Kurze Pause + AF-Assist (bei 40400/40402/5/1/40401)
                if (errCode == 40400 || errCode == 40402 || errCode == 5 || errCode == 1 || errCode == 40401) {
                    logSink(
                        LogTag.WLAN,
                        "Auslöser ($errCode, Status=$lastCameraStatus, Fokus=${_state.value.focusMode.code}/${_state.value.focusStatus.name}) – Neuversuch…",
                        false,
                    )
                    delay(180L)
                    pollQuickCameraEvent()
                    refreshAvailableApisInternal(captureClient)

                    if ("actTakePicture" !in availableApis && "startContShooting" in availableApis) {
                        if (triggerContinuousSingleShot()) return@withContext
                    }

                    if (!lastCameraStatus.equals("IDLE", ignoreCase = true)) {
                        waitUntilCameraIdle(650L)
                    }

                    // Ein gezielter AF-Lock Versuch bei Fokus-Blockade
                    if ((errCode == 40400 || errCode == 40402 || errCode == 1) &&
                        _state.value.focusMode != FocusMode.MF &&
                        "actHalfPressShutter" in availableApis
                    ) {
                        val hp = callRpcFull("actHalfPressShutter", JSONArray(), captureClient)
                        if (hp != null && !hp.has("error")) {
                            halfPressHeld = true
                            _state.value = _state.value.copy(halfPressActive = true, focusStatus = FocusLockStatus.FOCUSING)
                            for (attempt in 0 until 5) {
                                delay(90L)
                                pollQuickCameraEvent()
                                if (_state.value.focusStatus == FocusLockStatus.FOCUSED ||
                                    _state.value.focusStatus == FocusLockStatus.FAILED
                                ) {
                                    break
                                }
                            }
                            if (_state.value.focusStatus == FocusLockStatus.FOCUSED) {
                                resp = callRpcFull("actTakePicture", JSONArray(), captureClient)
                                url = resp?.optJSONArray("result")?.optJSONArray(0)?.optString(0).orEmpty()
                                if (url.startsWith("http")) {
                                    downloadPostviewAsync(url, _state.value)
                                    return@withContext
                                }
                                errCode = resp?.optJSONArray("error")?.optInt(0, 0) ?: -1
                                errText = resp?.optJSONArray("error")?.optString(1).orEmpty()
                                if (errCode == 40403 && handleAwaitTakePicture()) {
                                    return@withContext
                                }
                            }
                            callRpcFull("cancelHalfPressShutter", JSONArray(), captureClient)
                            halfPressHeld = false
                            _state.value = _state.value.copy(halfPressActive = false)
                            delay(180L)
                        }
                    } else {
                        // Direkter Neuversuch (z. B. nach 5=StillSaving oder in MF)
                        resp = callRpcFull("actTakePicture", JSONArray(), captureClient)
                        url = resp?.optJSONArray("result")?.optJSONArray(0)?.optString(0).orEmpty()
                        if (url.startsWith("http")) {
                            downloadPostviewAsync(url, _state.value)
                            return@withContext
                        }
                        errCode = resp?.optJSONArray("error")?.optInt(0, 0) ?: -1
                        errText = resp?.optJSONArray("error")?.optString(1).orEmpty()
                        if (errCode == 40403 && handleAwaitTakePicture()) {
                            return@withContext
                        }
                    }

                    // 6. STUFE 3: Release-Priority Bypass!
                    // Blockiert die ILCE-6600 im AF-S/AF-C wegen Sony-Fokuspriorität (40400/40402/1),
                    // schalten wir für exakt diesen Schuss kurz auf MF -> auslösen -> sofort zurück auf AF!
                    val origFocus = _state.value.focusMode
                    if (releasePriorityFallback &&
                        (errCode == 40400 || errCode == 40402 || errCode == 1) &&
                        origFocus != FocusMode.MF &&
                        ("setFocusMode" in availableApis || availableApis.isEmpty())
                    ) {
                        val swMf = callRpcFull("setFocusMode", JSONArray().put("MF"), captureClient)
                        if (swMf != null && !swMf.has("error")) {
                            temporaryMfOrigin = origFocus
                            delay(150L)
                            resp = callRpcFull("actTakePicture", JSONArray(), captureClient)
                            url = resp?.optJSONArray("result")?.optJSONArray(0)?.optString(0).orEmpty()
                            if (url.startsWith("http")) {
                                logSink(
                                    LogTag.WLAN,
                                    "Sofort-Auslöser aktiv (Fokus-Sperre kurz überbrückt). Tipp: Im Kamera-Menü 'Priorität bei AF-C/AF-S → Auslösen' wählen.",
                                    false,
                                )
                                downloadPostviewAsync(url, _state.value)
                                return@withContext
                            }
                            errCode = resp?.optJSONArray("error")?.optInt(0, 0) ?: -1
                            errText = resp?.optJSONArray("error")?.optString(1).orEmpty()
                            if (errCode == 40403 && handleAwaitTakePicture()) {
                                logSink(
                                    LogTag.WLAN,
                                    "Sofort-Auslöser aktiv (Fokus-Sperre kurz überbrückt).",
                                    false,
                                )
                                return@withContext
                            }
                        }
                    }
                }

                val curSnap = _state.value
                val shutterApis = availableApis.filter {
                    it.contains("Take", ignoreCase = true) ||
                        it.contains("Cont", ignoreCase = true) ||
                        it.contains("Movie", ignoreCase = true) ||
                        it.contains("Shoot", ignoreCase = true)
                }.sorted().joinToString(",")
                val friendly = when {
                    errCode == -1 -> "Kamera antwortet nicht – kurz erneut tippen"
                    errCode == 40400 && curSnap.shootMode == ShootMode.MOVIE ->
                        "Kamera steht auf Video – für Foto am Wahlrad umstellen"
                    errCode == 40400 || errCode == 40402 ->
                        "Kamera sperrt wegen AF-Fokuspriorität – im ILCE-6600 Menü 'Priorität bei AF-C → Auslösen' setzen"
                    errCode == 5 -> "Kamera speichert noch – bitte kurz warten"
                    errCode == 1 && "actTakePicture" !in availableApis && availableApis.isNotEmpty() ->
                        "Foto im aktuellen Kamera-Modus nicht aktiv – Wahlrad/Antrieb prüfen"
                    errCode == 1 -> "Kamera kurz beschäftigt – bitte nochmal tippen"
                    errCode == 40401 -> "Kamera nicht bereit (Fokus / SD-Karte prüfen)"
                    else -> "Auslösen fehlgeschlagen ($errCode${if (errText.isNotBlank()) ": $errText" else ""})"
                }
                logSink(
                    LogTag.WLAN,
                    "actTakePicture Fehler $errCode ($errText) [Status=$lastCameraStatus, Modus=${curSnap.shootMode.label}/${curSnap.cameraModeLabel}, Drive=${curSnap.driveMode}, Fokus=${curSnap.focusMode.code}/${curSnap.focusStatus.name}, APIs=$shutterApis]",
                    true,
                )
                _captureEvents.tryEmit(CaptureEvent.CaptureError(friendly))
            } finally {
                if (temporaryMfOrigin != null) {
                    delay(120L)
                    callRpcFull("setFocusMode", JSONArray().put(temporaryMfOrigin.code), captureClient)
                }
                if (halfPressHeld || _state.value.halfPressActive) {
                    callRpcFull("cancelHalfPressShutter", JSONArray(), captureClient)
                    _state.value = _state.value.copy(halfPressActive = false)
                    delay(140L)
                }
                _state.value = _state.value.copy(shutterBusy = false)
                shutterInFlight.set(false)
                pauseEventPollingUntilMs.set(System.currentTimeMillis() + 180L)
            }
        }
    }

    /**
     * Sony Imaging-Edge-Dateitransfer über /sony/avContent:
     * Schaltet bei Bedarf kurz auf "Contents Transfer", liest Videos (MP4 / XAVC S Proxy) & Fotos
     * direkt von der SD-Karte der ILCE-6600 aus und kehrt danach nahtlos in "Remote Shooting" zurück.
     */
    override suspend fun listCameraSdMedia(): CameraSdScanResult = withContext(Dispatchers.IO) {
        if (!shouldStayConnected || endpointUrl.isBlank()) {
            return@withContext CameraSdScanResult(emptyList(), false, "Keine Sony-Kamera per WLAN verbunden.")
        }
        val avUrl = endpointUrl.replace("/sony/camera", "/sony/avContent")
        pauseEventPollingUntilMs.set(System.currentTimeMillis() + 12_000L)
        var switchedToTransfer = false

        try {
            if ("setCameraFunction" in availableApis) {
                val sw = callRpcFull("setCameraFunction", JSONArray().put("Contents Transfer"), captureClient)
                if (sw != null && !sw.has("error")) {
                    switchedToTransfer = true
                    delay(650L)
                }
            }

            // Speicherquelle ermitteln (Standard: storage:memoryCard1)
            var storageUri = "storage:memoryCard1"
            val srcResp = callServiceRpcFull(
                serviceUrl = avUrl,
                method = "getSourceList",
                params = JSONArray().put(JSONObject().put("scheme", "storage")),
                client = captureClient,
                version = "1.0",
            )
            val firstSrc = srcResp?.optJSONArray("result")?.optJSONArray(0)?.optJSONObject(0)?.optString("source").orEmpty()
            if (firstSrc.isNotBlank()) storageUri = firstSrc

            val reqObj = JSONObject()
                .put("uri", storageUri)
                .put("stIdx", 0)
                .put("cnt", 40)
                .put("view", "flat")
                .put("sort", "descending")

            var listResp = callServiceRpcFull(avUrl, "getContentList", JSONArray().put(reqObj), captureClient, version = "1.3")
            if (listResp == null || listResp.has("error")) {
                reqObj.put("view", "date")
                listResp = callServiceRpcFull(avUrl, "getContentList", JSONArray().put(reqObj), captureClient, version = "1.3")
            }
            if (listResp == null || listResp.has("error")) {
                listResp = callServiceRpcFull(avUrl, "getContentList", JSONArray().put(reqObj), captureClient, version = "1.0")
            }

            val arr = listResp?.optJSONArray("result")?.optJSONArray(0)
            if (arr == null) {
                logSink(
                    LogTag.WLAN,
                    "SD-Kartenzugriff (avContent) im aktuellen Remote-Modus von ILCE-6600 nicht aktiv.",
                    false,
                )
                return@withContext CameraSdScanResult(
                    items = emptyList(),
                    supported = false,
                    message = "Die ILCE-6600 sperrt den SD-Transfer im Live-Remote-Modus. Für volle 4K/60fps-Videos: an der Kamera „An Smartphone senden“ nutzen oder Proxy-Aufnahme aktivieren.",
                )
            }

            val parsed = buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val content = item.optJSONObject("content") ?: continue
                    val originals = content.optJSONArray("original")
                    val firstOrig = originals?.optJSONObject(0)
                    val dlUrl = firstOrig?.optString("url").orEmpty()
                        .ifBlank { content.optString("largeUrl") }
                        .ifBlank { content.optString("smallUrl") }
                    if (!dlUrl.startsWith("http")) continue

                    val kindRaw = item.optString("contentKind").lowercase()
                    val fileName = firstOrig?.optString("fileName").orEmpty()
                        .ifBlank { item.optString("title") }
                        .ifBlank { "SONY_${i + 1}" }
                    val isMovie = kindRaw.contains("movie") || fileName.endsWith(".mp4", true) || fileName.endsWith(".mov", true)
                    val ext = fileName.substringAfterLast('.', if (isMovie) "MP4" else "JPG").uppercase()
                    val resHint = when {
                        kindRaw.contains("4k") || fileName.contains("4k", true) -> "4K 2160p Original"
                        kindRaw.contains("xavcs") -> "XAVC S Original (bis 60/120 fps)"
                        isMovie -> "Original-MP4 (Kamera-FPS)"
                        else -> "24 MP Original"
                    }
                    add(
                        CameraSdMediaItem(
                            uri = item.optString("uri").ifBlank { dlUrl },
                            title = fileName,
                            kind = if (isMovie) "movie" else "still",
                            createdTime = item.optString("createdTime").take(19).replace("T", " "),
                            downloadUrl = dlUrl,
                            thumbnailUrl = content.optString("thumbnailUrl").takeIf { it.startsWith("http") },
                            fileExt = ext,
                            resolutionHint = resHint,
                        )
                    )
                }
            }
            logSink(LogTag.WLAN, "Kamera-SD gelesen: ${parsed.size} Dateien gefunden (avContent).", false)
            CameraSdScanResult(
                items = parsed,
                supported = true,
                message = if (parsed.isEmpty()) "Keine übertragenen Dateien auf der SD-Karte gefunden." else "${parsed.size} Original-Dateien auf der Kamera-SD bereit.",
            )
        } finally {
            if (switchedToTransfer) {
                callRpcFull("setCameraFunction", JSONArray().put("Remote Shooting"), captureClient)
                delay(450L)
                ensureStreamAlive()
            }
            pauseEventPollingUntilMs.set(System.currentTimeMillis() + 300L)
        }
    }

    /**
     * Speicherschonender HQ-Streaming-Download direkt auf den Gerätespeicher (64-KB-Puffer, 0 MB RAM-Last):
     * Auch 500+ MB große 1080p-60fps- oder 4K-MP4s werden flüssig und ohne App-Überlastung übertragen.
     */
    override suspend fun downloadCameraSdMediaToFile(
        item: CameraSdMediaItem,
        destFile: java.io.File,
        onProgress: (Int) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!item.downloadUrl.startsWith("http")) return@withContext false
        pauseEventPollingUntilMs.set(System.currentTimeMillis() + 180_000L)
        var switchedToTransfer = false
        try {
            if ("setCameraFunction" in availableApis) {
                val sw = callRpcFull("setCameraFunction", JSONArray().put("Contents Transfer"), captureClient)
                if (sw != null && !sw.has("error")) {
                    switchedToTransfer = true
                    delay(450L)
                }
            }
            downloadClient.newCall(Request.Builder().url(item.downloadUrl).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                val body = resp.body ?: return@withContext false
                val total = body.contentLength()
                val buf = ByteArray(64 * 1024)
                var readSum = 0L
                var lastReportedPct = -1
                java.io.FileOutputStream(destFile).use { out ->
                    body.byteStream().use { inp ->
                        while (isActive) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            readSum += n
                            if (total > 0L) {
                                val pct = ((readSum * 100L) / total).toInt().coerceIn(1, 99)
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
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
                logSink(
                    LogTag.WLAN,
                    "HQ-Transfer fertig: ${item.title} (${String.format(Locale.GERMANY, "%.1f", readSum / (1024.0 * 1024.0))} MB).",
                    false,
                )
                true
            }
        } catch (err: Exception) {
            runCatching { destFile.delete() }
            logSink(LogTag.WLAN, "HQ-Transfer fehlgeschlagen (${item.title}): ${err.message}", true)
            false
        } finally {
            if (switchedToTransfer) {
                callRpcFull("setCameraFunction", JSONArray().put("Remote Shooting"), captureClient)
                delay(400L)
                ensureStreamAlive()
            }
            pauseEventPollingUntilMs.set(System.currentTimeMillis() + 300L)
        }
    }

    override suspend fun downloadCameraSdMedia(
        item: CameraSdMediaItem,
        onProgress: (Int) -> Unit,
    ): ByteArray? = withContext(Dispatchers.IO) {
        if (!item.downloadUrl.startsWith("http")) return@withContext null
        pauseEventPollingUntilMs.set(System.currentTimeMillis() + 60_000L)
        var switchedToTransfer = false
        try {
            if ("setCameraFunction" in availableApis) {
                val sw = callRpcFull("setCameraFunction", JSONArray().put("Contents Transfer"), captureClient)
                if (sw != null && !sw.has("error")) {
                    switchedToTransfer = true
                    delay(450L)
                }
            }
            downloadClient.newCall(Request.Builder().url(item.downloadUrl).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body ?: return@withContext null
                val total = body.contentLength()
                val out = java.io.ByteArrayOutputStream()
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
                logSink(LogTag.WLAN, "Kamera-Datei geladen: ${item.title} (${bytes.size / 1024} KB).", false)
                bytes
            }
        } catch (err: Exception) {
            logSink(LogTag.WLAN, "SD-Download fehlgeschlagen (${item.title}): ${err.message}", true)
            null
        } finally {
            if (switchedToTransfer) {
                callRpcFull("setCameraFunction", JSONArray().put("Remote Shooting"), captureClient)
                delay(400L)
                ensureStreamAlive()
            }
            pauseEventPollingUntilMs.set(System.currentTimeMillis() + 300L)
        }
    }

    private fun JSONArray?.toStringList(fallback: List<String>): List<String> {
        if (this == null || length() == 0) return fallback
        return List(length()) { optString(it) }.filter { it.isNotBlank() }
    }
}
