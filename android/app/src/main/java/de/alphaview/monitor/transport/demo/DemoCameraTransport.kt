package de.alphaview.monitor.transport.demo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin

class DemoCameraTransport(
    private val photoCache: PhotoCacheRepository,
) : CameraTransport {

    override val kind = ActiveTransportKind.DEMO
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(
        CameraState(
            modelName = "ILCE-6600",
            activeTransport = ActiveTransportKind.DEMO,
            connected = true,
            statusText = "Demo-Generator aktiv",
            fps = 30,
            wifiSignalBars = 4,
            wifiRssiDbm = -48,
            latencyMs = 12,
            batteryPercent = 84,
            cameraModeLabel = "M",
            meteringSupported = true,
            supportsFocusPull = true,
        )
    )
    override val state: StateFlow<CameraState> = _state.asStateFlow()

    private val _frames = MutableSharedFlow<LiveViewFrame>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val liveViewFrames: Flow<LiveViewFrame> = _frames.asSharedFlow()

    private var streamJob: Job? = null
    private var recTimerJob: Job? = null

    override suspend fun connect(
        cameraIp: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): Boolean {
        _state.value = _state.value.copy(
            activeTransport = ActiveTransportKind.DEMO,
            connected = true,
            statusText = "Demo-Generator aktiv",
            fps = 30,
            wifiSignalBars = 4,
            wifiRssiDbm = -48,
            latencyMs = 12,
            cameraModeLabel = _state.value.exposureMode.code,
            supportsFocusPull = true,
        )
        onLog(LogTag.SYS, "Demo-Generator gestartet (30 FPS, Fokus-Ebene & Belichtungsphysik).", false)
        startGeneratorLoop()
        return true
    }

    override suspend fun disconnect() {
        streamJob?.cancel()
        recTimerJob?.cancel()
        _state.value = _state.value.copy(connected = false, isRecording = false, fps = 0)
    }

    private fun startGeneratorLoop() {
        streamJob?.cancel()
        streamJob = scope.launch {
            var seq = 0
            while (isActive) {
                val now = System.currentTimeMillis()
                val bmp = renderSyntheticFrame(900, 600, _state.value, now / 1000f)
                _frames.tryEmit(LiveViewFrame(bmp, seq++, now))
                delay(33L)
            }
        }
    }

    private fun computeEvBrightness(s: CameraState): Float {
        val evComp = s.ev.replace("+", "").toFloatOrNull() ?: 0f
        if (s.exposureMode != ExposureMode.M) return 2f.pow((evComp * 0.5f).coerceIn(-2f, 2f))
        val shutter = parseShutter(s.shutterSpeed)
        val fNum = s.fNumber.toFloatOrNull() ?: 2.8f
        val iso = if (s.iso == "AUTO") 400f else (s.iso.toFloatOrNull() ?: 400f)
        val ev = log2(shutter / (1f / 125f)) + 2f * log2(2.8f / fNum) + log2(iso / 400f) + evComp
        return 2f.pow((ev * 0.48f).coerceIn(-2.2f, 2.2f))
    }

    private fun parseShutter(raw: String): Float {
        val clean = raw.replace("\"", "")
        if ("/" in clean) {
            val parts = clean.split("/")
            val n = parts.getOrNull(0)?.toFloatOrNull() ?: 1f
            val d = parts.getOrNull(1)?.toFloatOrNull() ?: 125f
            return n / d.coerceAtLeast(1f)
        }
        return clean.toFloatOrNull() ?: (1f / 125f)
    }

    private fun renderSyntheticFrame(w: Int, h: Int, s: CameraState, timeSec: Float): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val gain = computeEvBrightness(s)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Architectural studio backdrop
        paint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            scaleRgb(0x2B, 0x31, 0x3C, gain),
            scaleRgb(0x1E, 0x22, 0x29, gain),
            Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null

        // Bright daylight window (triggers Zebra at high ISO / slow shutter)
        paint.color = scaleRgb(0xF2, 0xF7, 0xFF, gain)
        c.drawRect(w * 0.58f, h * 0.08f, w * 0.93f, h * 0.58f, paint)

        // Focus sharpness visual cue on Siemens target (foreground depth 0.22)
        val fgSharp = (1f - abs(s.focusPlane - 0.22f) * 3f).coerceIn(0.25f, 1f)
        paint.color = scaleRgb(0xEC, 0xEF, 0xF3, gain)
        paint.alpha = (255 * fgSharp).toInt()
        c.drawRect(w * 0.09f, h * 0.36f, w * 0.31f, h * 0.80f, paint)

        // Animated brass calibration pendulum (midground depth 0.42)
        val swing = sin(timeSec * 1.45f) * 0.24f
        val px = w * 0.45f
        val py = h * 0.12f
        val bx = px + sin(swing) * (h * 0.20f)
        val by = py + cos(swing) * (h * 0.20f)
        paint.alpha = 255
        paint.color = scaleRgb(0xD4, 0xA6, 0x4A, gain)
        paint.strokeWidth = 3f
        c.drawLine(px, py, bx, by, paint)
        c.drawCircle(bx, by, w * 0.02f, paint)
        return bmp
    }

    private fun scaleRgb(r: Int, g: Int, b: Int, gain: Float): Int = Color.rgb(
        (r * gain).toInt().coerceIn(0, 255),
        (g * gain).toInt().coerceIn(0, 255),
        (b * gain).toInt().coerceIn(0, 255),
    )

    override suspend fun setShootMode(mode: de.alphaview.monitor.model.ShootMode): Boolean {
        _state.value = _state.value.copy(shootMode = mode)
        return true
    }

    override suspend fun setExposureMode(mode: ExposureMode) {
        _state.value = _state.value.copy(exposureMode = mode)
    }

    override suspend fun setShutterSpeed(value: String) {
        _state.value = _state.value.copy(shutterSpeed = value)
    }

    override suspend fun setFNumber(value: String) {
        _state.value = _state.value.copy(fNumber = value)
    }

    override suspend fun setIso(value: String) {
        _state.value = _state.value.copy(iso = value)
    }

    override suspend fun setEv(value: String) {
        _state.value = _state.value.copy(ev = value)
    }

    override suspend fun setFocusMode(mode: FocusMode) {
        _state.value = _state.value.copy(focusMode = mode)
    }

    override suspend fun setTouchAf(normX: Float, normY: Float) {
        val targetDepth = when {
            (normX < 0.34f && normY >= 0.32f) || (normX >= 0.65f && normY >= 0.46f) -> 0.22f
            normX in 0.34f..0.76f && normY in 0.24f..0.78f -> 0.42f
            else -> 0.80f
        }
        val boxHalf = 0.055f
        val frame = de.alphaview.monitor.model.CameraFocusFrame(
            left = (normX - boxHalf).coerceIn(0f, 1f),
            top = (normY - boxHalf * 1.4f).coerceIn(0f, 1f),
            right = (normX + boxHalf).coerceIn(0f, 1f),
            bottom = (normY + boxHalf * 1.4f).coerceIn(0f, 1f),
            category = de.alphaview.monitor.model.FocusFrameCategory.PHASE_AF,
            status = de.alphaview.monitor.model.FocusFrameState.FOCUSED,
        )
        _state.value = _state.value.copy(
            focusPlane = targetDepth,
            focusStatus = de.alphaview.monitor.model.FocusLockStatus.FOCUSED,
            cameraFocusFrames = listOf(frame),
            touchAf = TouchAfPoint(normX, normY, locked = true),
        )
    }

    override suspend fun setHalfPress(active: Boolean) {
        _state.value = _state.value.copy(
            halfPressActive = active,
            focusStatus = if (active) de.alphaview.monitor.model.FocusLockStatus.FOCUSED else de.alphaview.monitor.model.FocusLockStatus.IDLE,
        )
    }

    override suspend fun triggerRefocus(): Boolean {
        val cx = _state.value.touchAf?.x ?: 0.45f
        val cy = _state.value.touchAf?.y ?: 0.46f
        val boxHalf = 0.058f
        _state.value = _state.value.copy(
            halfPressActive = true,
            focusStatus = de.alphaview.monitor.model.FocusLockStatus.FOCUSING,
            cameraFocusFrames = listOf(
                de.alphaview.monitor.model.CameraFocusFrame(
                    left = (cx - boxHalf).coerceIn(0f, 1f),
                    top = (cy - boxHalf * 1.4f).coerceIn(0f, 1f),
                    right = (cx + boxHalf).coerceIn(0f, 1f),
                    bottom = (cy + boxHalf * 1.4f).coerceIn(0f, 1f),
                    category = de.alphaview.monitor.model.FocusFrameCategory.PHASE_AF,
                    status = de.alphaview.monitor.model.FocusFrameState.MAIN,
                )
            ),
        )
        delay(260L)
        _state.value = _state.value.copy(
            halfPressActive = false,
            focusStatus = de.alphaview.monitor.model.FocusLockStatus.FOCUSED,
            cameraFocusFrames = listOf(
                de.alphaview.monitor.model.CameraFocusFrame(
                    left = (cx - boxHalf).coerceIn(0f, 1f),
                    top = (cy - boxHalf * 1.4f).coerceIn(0f, 1f),
                    right = (cx + boxHalf).coerceIn(0f, 1f),
                    bottom = (cy + boxHalf * 1.4f).coerceIn(0f, 1f),
                    category = de.alphaview.monitor.model.FocusFrameCategory.PHASE_AF,
                    status = de.alphaview.monitor.model.FocusFrameState.FOCUSED,
                )
            ),
            touchAf = TouchAfPoint(cx, cy, locked = true),
        )
        return true
    }

    override suspend fun setWhiteBalance(mode: String) {
        _state.value = _state.value.copy(whiteBalance = mode)
    }

    override suspend fun setDriveMode(mode: String) {
        _state.value = _state.value.copy(driveMode = mode)
    }

    override suspend fun setSelfTimer(seconds: Int) {
        _state.value = _state.value.copy(selfTimerSec = seconds)
    }

    override suspend fun setMeteringMode(mode: de.alphaview.monitor.model.MeteringMode): Boolean {
        _state.value = _state.value.copy(meteringMode = mode, meteringSupported = true)
        return true
    }

    override suspend fun zoomStep(directionIn: Boolean) {
        val next = (_state.value.zoomRatio + if (directionIn) 0.25f else -0.25f).coerceIn(1f, 4f)
        _state.value = _state.value.copy(zoomRatio = next)
    }

    override suspend fun pullFocus(step: Int) {
        val next = (_state.value.focusPlane + step * 0.02f).coerceIn(0f, 1f)
        _state.value = _state.value.copy(focusMode = FocusMode.MF, focusPlane = next)
    }

    override suspend fun toggleMovieRec() {
        val next = _state.value.recordingState == de.alphaview.monitor.model.RecordingState.IDLE
        recTimerJob?.cancel()
        if (next) {
            _state.value = _state.value.copy(
                recordingState = de.alphaview.monitor.model.RecordingState.STARTING,
                recSeconds = 0,
            )
            delay(280L)
            _state.value = _state.value.copy(
                isRecording = true,
                recordingState = de.alphaview.monitor.model.RecordingState.RECORDING,
                cameraStatusRaw = "MovieRecording",
                recSeconds = 0,
            )
            recTimerJob = scope.launch {
                while (isActive && _state.value.isRecording) {
                    delay(1000L)
                    _state.value = _state.value.copy(recSeconds = _state.value.recSeconds + 1)
                }
            }
        } else {
            _state.value = _state.value.copy(
                recordingState = de.alphaview.monitor.model.RecordingState.STOPPING,
            )
            delay(200L)
            _state.value = _state.value.copy(
                isRecording = false,
                recordingState = de.alphaview.monitor.model.RecordingState.IDLE,
                cameraStatusRaw = "IDLE",
                recSeconds = 0,
            )
        }
    }

    override suspend fun actTakePicture() {
        val snap = _state.value
        val hqBmp = renderSyntheticFrame(2400, 1600, snap, System.currentTimeMillis() / 1000f)
        val out = ByteArrayOutputStream()
        hqBmp.compress(Bitmap.CompressFormat.JPEG, 96, out)
        hqBmp.recycle()
        photoCache.ingestOriginalHqJpeg(
            originalBytes = out.toByteArray(),
            shutter = snap.shutterSpeed,
            fNumber = snap.fNumber,
            iso = snap.iso,
            ev = snap.ev,
        )
    }
}
