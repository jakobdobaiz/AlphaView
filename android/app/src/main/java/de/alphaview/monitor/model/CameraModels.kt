package de.alphaview.monitor.model

import android.graphics.Bitmap
import java.io.File

enum class AlphaViewThemeMode(val label: String) {
    PURE_WHITE("Pure White"),
    GOOGLE_TONAL("Google Tonal"),
    DAYLIGHT_CONTRAST("Daylight Contrast"),
    CINEMA_NEUTRAL("Cinema Neutral"),
}

enum class RailSide { RIGHT, LEFT }

enum class TransportMode(val label: String) {
    AUTO("Auto"),
    WIFI("WLAN"),
    USB("USB"),
    DEMO("Demo"),
}

enum class ActiveTransportKind { WIFI, USB, DEMO, DISCONNECTED }

enum class ShootMode(val label: String, val sonyCode: String) {
    STILL("Foto", "still"),
    MOVIE("Video", "movie"),
}

enum class ShootModeOverride(val label: String) {
    AUTO("Auto (Kamera)"),
    STILL("Foto"),
    MOVIE("Video"),
}

enum class ExposureMode(val code: String) { M("M"), A("A"), S("S"), P("P") }

enum class ExposureParam(val label: String) {
    SHUTTER("Zeit"),
    APERTURE("Blende"),
    ISO("ISO"),
    EV("EV"),
}

enum class FocusMode(val code: String) {
    AF_S("AF-S"),
    AF_C("AF-C"),
    DMF("DMF"),
    MF("MF"),
}

enum class FocusLockStatus { IDLE, FOCUSING, FOCUSED, FAILED }

enum class RecordingState { IDLE, STARTING, RECORDING, STOPPING }

enum class FocusFrameCategory { CONTRAST_AF, PHASE_AF, FACE, TRACKING }

enum class FocusFrameState { NORMAL, MAIN, FOCUSED, SELECTED }

data class CameraFocusFrame(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val category: FocusFrameCategory = FocusFrameCategory.PHASE_AF,
    val status: FocusFrameState = FocusFrameState.NORMAL,
)

enum class MeteringMode(val label: String, val sonyCode: String) {
    MULTI("Multi", "Multi"),
    CENTER("Mitte", "Center"),
    SPOT("Spot", "Spot"),
}

enum class PeakingColor(val label: String, val argb: Int) {
    RED("Rot", 0xFFFF2419.toInt()),
    YELLOW("Gelb", 0xFFFFD60A.toInt()),
    BLUE("Blau", 0xFF1284FF.toInt()),
    WHITE("Weiß", 0xFFFFFFFF.toInt()),
}

enum class PeakingSensitivity(val label: String, val threshold: Float) {
    LOW("Niedrig", 0.24f),
    MEDIUM("Mittel", 0.14f),
    HIGH("Hoch", 0.08f),
}

enum class ZebraLevel(val percent: Int) {
    Z80(80), Z90(90), Z95(95)
}

enum class PostviewTransferQuality(val label: String, val sonyValue: String) {
    FAST_2M("Schnell (2 MP)", "2M"),
    ORIGINAL("Original (24 MP)", "Original"),
}

enum class VideoProxyQuality(
    val label: String,
    val shortLabel: String,
    val width: Int,
    val height: Int,
    val bitrateBps: Int,
    val fps: Int,
    val mbPerMinHint: String,
) {
    HD_720P("720p Kompakt", "720p", 1280, 720, 4_000_000, 30, "~30 MB/Min."),
    FHD_1080P("1080p Full HD", "1080p", 1920, 1080, 8_000_000, 30, "~60 MB/Min."),
    FHD_1080P_60("1080p 60fps", "1080p 60", 1920, 1080, 16_000_000, 60, "~120 MB/Min."),
    QHD_1440P_60("1440p QHD 60fps", "1440p 60", 2560, 1440, 24_000_000, 60, "~180 MB/Min."),
}

data class CameraSdMediaItem(
    val uri: String,
    val title: String,
    val kind: String, // "movie" | "still"
    val createdTime: String,
    val downloadUrl: String,
    val thumbnailUrl: String? = null,
    val fileExt: String = "MP4",
    val resolutionHint: String = "",
    val sizeBytes: Long = 0L,
    val sourceKind: String = "wifi_av", // "usb_mtp" | "wifi_dlna" | "wifi_av"
    val mtpObjectHandle: Int = 0,
)

data class CameraSdScanResult(
    val items: List<CameraSdMediaItem>,
    val supported: Boolean,
    val message: String,
    val sourceLabel: String = "",
)

data class OverlaySettings(
    val reels916: Boolean = false,
    val goldenRatio: Boolean = false,
    val goldenSpiral: Boolean = false,
    val ruleOfThirds: Boolean = true,
    val centerSafe90: Boolean = false,
    val cinema239: Boolean = false,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val rotationDeg: Int = 0, // 0, 90, 180, 270
    val offsetX: Float = 0f,  // -0.25f .. +0.25f
    val offsetY: Float = 0f,  // -0.25f .. +0.25f
) {
    fun anyEnabled(): Boolean =
        reels916 || goldenRatio || goldenSpiral || ruleOfThirds || centerSafe90 || cinema239

    fun hasTransform(): Boolean =
        flipH || flipV || (rotationDeg % 360 != 0) ||
            kotlin.math.abs(offsetX) > 0.001f || kotlin.math.abs(offsetY) > 0.001f

    fun clearOverlays(): OverlaySettings = copy(
        reels916 = false,
        goldenRatio = false,
        goldenSpiral = false,
        ruleOfThirds = false,
        centerSafe90 = false,
        cinema239 = false,
    )

    fun resetTransform(): OverlaySettings = copy(
        flipH = false,
        flipV = false,
        rotationDeg = 0,
        offsetX = 0f,
        offsetY = 0f,
    )
}

enum class GalleryViewMode(val label: String) {
    GRID("Gitter"),
    PREVIEW("Vorschau"),
    SINGLE("Einzel"),
    LIST("Liste"),
}

enum class ToastKind { INFO, LOADING, SUCCESS, ERROR }

data class ToastBannerState(
    val id: Long = System.currentTimeMillis(),
    val text: String,
    val kind: ToastKind = ToastKind.INFO,
    val previewFile: File? = null,
)

data class LiveHistogramMetrics(
    val bins: FloatArray = FloatArray(48),
    val redBins: FloatArray = FloatArray(48),
    val greenBins: FloatArray = FloatArray(48),
    val blueBins: FloatArray = FloatArray(48),
    val exposureBalanceEv: Float = 0f, // -2.0 .. +2.0 geschätzt aus LiveView-Luminanz
    val highlightClipPct: Float = 0f,
    val shadowClipPct: Float = 0f,
)

data class UserSettings(
    val theme: AlphaViewThemeMode = AlphaViewThemeMode.PURE_WHITE,
    val railSide: RailSide = RailSide.RIGHT,
    val transportMode: TransportMode = TransportMode.AUTO,
    val shootModeOverride: ShootModeOverride = ShootModeOverride.AUTO,
    val cameraDeviceName: String = "ILCE-6600",
    val wifiSsid: String = "DIRECT-kxE1:ILCE-6600",
    val wifiPassword: String = "wzJYgaYy",
    val cameraIp: String = "192.168.122.1",
    val peakingEnabled: Boolean = false,
    val peakingColor: PeakingColor = PeakingColor.RED,
    val peakingSensitivity: PeakingSensitivity = PeakingSensitivity.MEDIUM,
    val zebraEnabled: Boolean = false,
    val zebraLevel: ZebraLevel = ZebraLevel.Z90,
    val zebraShadowsEnabled: Boolean = true,
    val histogramEnabled: Boolean = false,
    val mirrorEnabled: Boolean = false,
    val loupeEnabled: Boolean = false,
    val loupeZoom: Float = 2.0f,
    val showCameraFocusFrames: Boolean = true,
    val recordProxyVideo: Boolean = true,
    val videoProxyQuality: VideoProxyQuality = VideoProxyQuality.FHD_1080P,
    val releasePriorityFallback: Boolean = true,
    val postviewQuality: PostviewTransferQuality = PostviewTransferQuality.FAST_2M,
    val galleryViewMode: GalleryViewMode = GalleryViewMode.GRID,
    val overlays: OverlaySettings = OverlaySettings(),
)

data class TouchAfPoint(
    val x: Float,
    val y: Float,
    val locked: Boolean = true,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class CameraState(
    val modelName: String = "ILCE-6600",
    val activeTransport: ActiveTransportKind = ActiveTransportKind.DISCONNECTED,
    val connected: Boolean = false,
    val statusText: String = "Verbinde…",
    val cameraStatusRaw: String = "IDLE",
    val fps: Int = 0,
    val wifiSignalBars: Int = 0, // 0..4 Balken (echter RSSI / NetworkCapabilities)
    val wifiRssiDbm: Int? = null,
    val latencyMs: Int? = null, // echte gemessene RPC-Latenz in ms
    val batteryPercent: Int = 100,
    val shootMode: ShootMode = ShootMode.STILL,
    val shootModeSupported: Boolean = true,
    val exposureMode: ExposureMode = ExposureMode.M,
    val cameraModeLabel: String = "M", // Automatisch erkannter Kameramodus: M, A, S, P, AUTO, SCN, Video, S&Q, PANO…
    val shutterSpeed: String = "1/125",
    val fNumber: String = "2.8",
    val iso: String = "400",
    val ev: String = "0.0",
    val shutterCandidates: List<String> = DEFAULT_SHUTTER_CANDIDATES,
    val apertureCandidates: List<String> = DEFAULT_APERTURE_CANDIDATES,
    val isoCandidates: List<String> = DEFAULT_ISO_CANDIDATES,
    val evCandidates: List<String> = DEFAULT_EV_CANDIDATES,
    val focusMode: FocusMode = FocusMode.AF_C,
    val focusModeCandidates: List<FocusMode> = listOf(FocusMode.AF_S, FocusMode.AF_C, FocusMode.DMF, FocusMode.MF),
    val focusStatus: FocusLockStatus = FocusLockStatus.IDLE,
    val cameraFocusFrames: List<CameraFocusFrame> = emptyList(),
    val whiteBalance: String = "Auto WB",
    val whiteBalanceCandidates: List<String> = DEFAULT_WB_CANDIDATES,
    val driveMode: String = "Single",
    val driveModeCandidates: List<String> = DEFAULT_DRIVE_CANDIDATES,
    val selfTimerSec: Int = 0,
    val selfTimerCandidates: List<Int> = listOf(0, 2, 10),
    val meteringMode: MeteringMode = MeteringMode.MULTI,
    val meteringSupported: Boolean = false,
    val wifiCapabilitiesKnown: Boolean = false,
    val canSetFocusMode: Boolean = true,
    val canSetWhiteBalance: Boolean = true,
    val canSetDriveMode: Boolean = true,
    val canSetSelfTimer: Boolean = true,
    val canHalfPress: Boolean = true,
    val canTouchAf: Boolean = true,
    val canSetShutter: Boolean = true,
    val canSetAperture: Boolean = true,
    val canSetIso: Boolean = true,
    val canSetEv: Boolean = true,
    val focusPlane: Float = 0.42f,
    val halfPressActive: Boolean = false,
    val shutterBusy: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val isRecording: Boolean = false,
    val recordingState: RecordingState = RecordingState.IDLE,
    val recSeconds: Int = 0,
    val touchAf: TouchAfPoint? = null,
    val supportsFocusPull: Boolean = false,
)

data class LiveViewFrame(
    val bitmap: Bitmap,
    val sequence: Int,
    val timestampMs: Long,
)

data class CachedPhoto(
    val id: String,
    val filename: String,
    val timestampMs: Long,
    val thumbFile: File,
    val previewFile: File,
    val hqFile: File,
    val hqSizeBytes: Long,
    val width: Int,
    val height: Int,
    val shutterSpeed: String,
    val fNumber: String,
    val iso: String,
    val ev: String,
    val savedToMediaStore: Boolean = false,
)

data class CachedVideoClip(
    val id: String,
    val filename: String,
    val timestampMs: Long,
    val mp4File: File,
    val thumbFile: File,
    val durationSec: Int,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val fps: Int = 30,
    val qualityLabel: String = "${height}p · 30 fps",
    val savedToMediaStore: Boolean = false,
)

enum class LogTag { WLAN, USB, SYS }

data class DiagnosticLog(
    val time: String,
    val tag: LogTag,
    val message: String,
    val isError: Boolean = false,
)

val DEFAULT_SHUTTER_CANDIDATES = listOf(
    "1/4000", "1/3200", "1/2500", "1/2000", "1/1600", "1/1250", "1/1000",
    "1/800", "1/640", "1/500", "1/400", "1/320", "1/250", "1/200", "1/160",
    "1/125", "1/100", "1/80", "1/60", "1/50", "1/40", "1/30", "1/25", "1/15", "1/8", "1/4"
)

val DEFAULT_APERTURE_CANDIDATES = listOf(
    "1.4", "1.6", "1.8", "2.0", "2.2", "2.5", "2.8", "3.2", "3.5",
    "4.0", "4.5", "5.0", "5.6", "6.3", "7.1", "8.0", "9.0", "11", "13", "16", "22"
)

val DEFAULT_ISO_CANDIDATES = listOf(
    "AUTO", "100", "125", "160", "200", "250", "320", "400", "500", "640",
    "800", "1000", "1250", "1600", "2000", "2500", "3200", "6400", "12800", "25600"
)

val DEFAULT_EV_CANDIDATES = listOf(
    "-3.0", "-2.7", "-2.3", "-2.0", "-1.7", "-1.3", "-1.0", "-0.7", "-0.3",
    "0.0", "+0.3", "+0.7", "+1.0", "+1.3", "+1.7", "+2.0", "+2.3", "+2.7", "+3.0"
)

val DEFAULT_WB_CANDIDATES = listOf(
    "Auto WB", "Daylight", "Shade", "Cloudy", "Incandescent", "Fluorescent: Warm White"
)

val DEFAULT_DRIVE_CANDIDATES = listOf(
    "Single", "Continuous", "Spd Priority Cont."
)
