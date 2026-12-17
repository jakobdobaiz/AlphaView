package de.alphaview.monitor.transport.wifi

import android.content.Context
import android.graphics.BitmapFactory
import de.alphaview.monitor.data.PhotoCacheRepository
import de.alphaview.monitor.model.ActiveTransportKind
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.FocusMode
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.LogTag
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
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * Sony ScalarWebAPI (JSON-RPC 1.0) WLAN-Transport:
 * - Zwingende WLAN-Bindung über WifiNetworkBinder (kein Mobilfunk-Fallback)
 * - Parallele SSDP M-SEARCH Erkennung (dd.xml -> X_ScalarWebAPI_ActionList_URL) + Port-Scan :10000/:8080
 * - Handshake: getAvailableApiList, startRecMode, setPostviewImageSize(["Original"]), startLiveview
 * - Binärer LiveView-Stream-Parser (0xFF, 0x01, 0x24 0x35 0x68 0x79) mit Puffer-Wiederverwendung & Frame-Drop
 * - Kontinuierliches getEvent([false]) Polling inkl. Hintergrund-Download für takePictureUrl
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

    // Drop oldest frames immediately on backpressure for minimal LiveView latency
    private val _frames = MutableSharedFlow<LiveViewFrame>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val liveViewFrames: Flow<LiveViewFrame> = _frames.asSharedFlow()

    private var httpClient: OkHttpClient = wifiBinder.createBoundOkHttpClient(null)
    private var endpointUrl: String = ""
    private var liveViewJob: Job? = null
    private var eventJob: Job? = null
    private var recTimerJob: Job? = null
    private var logSink: (LogTag, String, Boolean) -> Unit = { _, _, _ -> }

    private var targetSsid: String = "DIRECT-3KE1:ILCE-6600"
    private var targetPassword: String = "5nwSWMXQw"

    fun configureWifiCredentials(ssid: String, password: String) {
        targetSsid = ssid.ifBlank { "DIRECT-3KE1:ILCE-6600" }
        targetPassword = password
    }

    override suspend fun connect(
        cameraIp: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        logSink = onLog
        onLog(LogTag.WLAN, "Prüfe bestehendes Kamera-WLAN oder verbinde direkt mit $targetSsid…", false)
        val bindResult = wifiBinder.bindToCameraWifi(ssid = targetSsid, passphrase = targetPassword)
        if (bindResult.network == null) {
            onLog(
                LogTag.WLAN,
                "WLAN $targetSsid nicht gebunden. Bitte an der ILCE-6600 „Smartphone-Steuerung“ aktivieren und Systemdialog bestätigen.",
                true,
            )
        } else if (bindResult.reusedExistingWifi) {
            onLog(LogTag.WLAN, "Bestehendes Kamera-WLAN sofort gebunden (bindProcessToNetwork aktiv).", false)
        } else {
            onLog(LogTag.WLAN, "Direkt mit $targetSsid verbunden (bindProcessToNetwork aktiv).", false)
        }
        httpClient = wifiBinder.createBoundOkHttpClient(bindResult.network)

        val resolvedIp = cameraIp.ifBlank { "192.168.122.1" }
        onLog(LogTag.WLAN, "Prüfe Sony ScalarWebAPI parallel (:10000, :8080 & SSDP) auf $resolvedIp…", false)
        val discovered = discoverEndpoint(resolvedIp)
        if (discovered == null) {
            onLog(LogTag.WLAN, "Keine Sony ScalarWebAPI erreichbar unter $resolvedIp (:10000 / :8080).", true)
            _state.value = _state.value.copy(connected = false, statusText = "WLAN-Kamera nicht gefunden")
            return@withContext false
        }

        endpointUrl = discovered
        onLog(LogTag.WLAN, "Kamera-Endpunkt erkannt: $endpointUrl", false)

        // Sony Handshake strictly version "1.0"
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

        val liveUrl = callRpc("startLiveview")?.optString(0).orEmpty()
        _state.value = _state.value.copy(
            connected = true,
            statusText = "WLAN aktiv ($resolvedIp)",
            supportsFocusPull = false,
        )

        if (liveUrl.isNotBlank()) {
            startLiveViewReader(liveUrl)
        }
        startEventPolling()
        true
    }

    override suspend fun disconnect() {
        liveViewJob?.cancel()
        eventJob?.cancel()
        recTimerJob?.cancel()
        wifiBinder.unbind()
        _state.value = _state.value.copy(connected = false, isRecording = false, recSeconds = 0, fps = 0)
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
        // Fast-path: check direct ILCE-6600 ports first without blocking 1.4s on SSDP timeout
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
            val xml = httpClient.newCall(Request.Builder().url(ddUrl).build()).execute()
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
        httpClient.newCall(Request.Builder().url(url).post(body).build()).execute().use { resp ->
            if (resp.isSuccessful) url else null
        }
    }.getOrNull()

    private fun callRpc(method: String, params: JSONArray = JSONArray()): JSONArray? = runCatching {
        val payload = JSONObject()
            .put("method", method)
            .put("params", params)
            .put("id", rpcId.getAndIncrement())
            .put("version", "1.0")
            .toString()
            .toRequestBody("application/json".toMediaType())

        httpClient.newCall(Request.Builder().url(endpointUrl).post(payload).build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val json = JSONObject(raw)
            json.optJSONArray("result")
        }
    }.getOrNull()

    /**
     * Binärer Sony LiveView Parser:
     * Common Header: [0]=0xFF, [1]=0x01, [2..3]=Seq, [4..7]=Timestamp
     * Payload Header (128B): [0..3]=0x24 0x35 0x68 0x79, [4..6]=JPEG Size (BE), [7]=Padding
     */
    private fun startLiveViewReader(liveViewUrl: String) {
        liveViewJob?.cancel()
        liveViewJob = scope.launch {
            var reusableJpegBuffer = ByteArray(256 * 1024)
            val payloadHeader = ByteArray(128)
            var frameCount = 0
            var fpsWindowStart = System.currentTimeMillis()

            runCatching {
                httpClient.newCall(Request.Builder().url(liveViewUrl).build()).execute().use { resp ->
                    val bodyStream = resp.body?.byteStream() ?: return@use
                    val stream = DataInputStream(BufferedInputStream(bodyStream, 32 * 1024))
                    while (isActive) {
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

                        if (jpegSize > reusableJpegBuffer.size) {
                            reusableJpegBuffer = ByteArray(jpegSize + 16384)
                        }
                        stream.readFully(reusableJpegBuffer, 0, jpegSize)
                        if (paddingSize > 0) stream.skipBytes(paddingSize)

                        if (payloadType == 0x01) {
                            val bmp = BitmapFactory.decodeByteArray(reusableJpegBuffer, 0, jpegSize)
                            if (bmp != null) {
                                _frames.tryEmit(LiveViewFrame(bmp, seq, timestamp))
                                frameCount++
                                val now = System.currentTimeMillis()
                                if (now - fpsWindowStart >= 1000L) {
                                    _state.value = _state.value.copy(fps = frameCount)
                                    frameCount = 0
                                    fpsWindowStart = now
                                }
                            }
                        }
                    }
                }
            }.onFailure {
                logSink(LogTag.WLAN, "LiveView-Stream getrennt: ${it.message}", true)
            }
        }
    }

    private fun startEventPolling() {
        eventJob?.cancel()
        eventJob = scope.launch {
            while (isActive) {
                val res = callRpc("getEvent", JSONArray().put(false))
                if (res != null) {
                    parseSonyEventArray(res)
                }
                delay(450L)
            }
        }
    }

    private fun parseSonyEventArray(events: JSONArray) {
        var cur = _state.value
        for (i in 0 until events.length()) {
            val obj = events.optJSONObject(i) ?: continue
            when (obj.optString("type")) {
                "fNumber" -> cur = cur.copy(
                    fNumber = obj.optString("currentFNumber", cur.fNumber),
                    apertureCandidates = obj.optJSONArray("fNumberCandidates").toStringList(cur.apertureCandidates),
                )
                "shutterSpeed" -> cur = cur.copy(
                    shutterSpeed = obj.optString("currentShutterSpeed", cur.shutterSpeed),
                    shutterCandidates = obj.optJSONArray("shutterSpeedCandidates").toStringList(cur.shutterCandidates),
                )
                "isoSpeedRate" -> cur = cur.copy(
                    iso = obj.optString("currentIsoSpeedRate", cur.iso),
                    isoCandidates = obj.optJSONArray("isoSpeedRateCandidates").toStringList(cur.isoCandidates),
                )
                "exposureMode" -> {
                    val m = obj.optString("currentExposureMode")
                    ExposureMode.entries.firstOrNull { it.code.equals(m, true) }?.let {
                        cur = cur.copy(exposureMode = it)
                    }
                }
                "exposureCompensation" -> {
                    val idx = obj.optInt("currentExposureCompensation", 0)
                    val evFloat = idx / 3f
                    val evText = if (evFloat > 0.05f) "+%.1f".format(evFloat) else "%.1f".format(evFloat)
                    cur = cur.copy(ev = evText)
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
                httpClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    val bytes = resp.body?.bytes() ?: return@use
                    photoCache.ingestOriginalHqJpeg(
                        originalBytes = bytes,
                        shutter = snapshot.shutterSpeed,
                        fNumber = snapshot.fNumber,
                        iso = snapshot.iso,
                        ev = snapshot.ev,
                    )
                    logSink(LogTag.WLAN, "Original-HQ Foto geladen (${bytes.size / 1024} KB).", false)
                }
            }
        }
    }

    override suspend fun setExposureMode(mode: ExposureMode) {
        _state.value = _state.value.copy(exposureMode = mode)
        withContext(Dispatchers.IO) { callRpc("setExposureMode", JSONArray().put(mode.code)) }
    }

    override suspend fun setShutterSpeed(value: String) {
        _state.value = _state.value.copy(shutterSpeed = value)
        withContext(Dispatchers.IO) { callRpc("setShutterSpeed", JSONArray().put(value)) }
    }

    override suspend fun setFNumber(value: String) {
        _state.value = _state.value.copy(fNumber = value)
        withContext(Dispatchers.IO) { callRpc("setFNumber", JSONArray().put(value)) }
    }

    override suspend fun setIso(value: String) {
        _state.value = _state.value.copy(iso = value)
        withContext(Dispatchers.IO) { callRpc("setIsoSpeedRate", JSONArray().put(value)) }
    }

    override suspend fun setEv(value: String) {
        _state.value = _state.value.copy(ev = value)
        val idx = ((value.replace("+", "").toFloatOrNull() ?: 0f) * 3f).roundToInt()
        withContext(Dispatchers.IO) { callRpc("setExposureCompensation", JSONArray().put(idx)) }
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
