package de.alphaview.monitor.transport

import de.alphaview.monitor.model.ActiveTransportKind
import de.alphaview.monitor.model.CameraSdMediaItem
import de.alphaview.monitor.model.CameraSdScanResult
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.FocusMode
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.LogTag
import de.alphaview.monitor.model.MeteringMode
import de.alphaview.monitor.model.ShootMode
import de.alphaview.monitor.model.TransportMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface CameraTransport {
    val kind: ActiveTransportKind
    val state: StateFlow<CameraState>
    val liveViewFrames: Flow<LiveViewFrame>

    suspend fun connect(cameraIp: String, onLog: (LogTag, String, Boolean) -> Unit): Boolean
    suspend fun disconnect()
    suspend fun ensureStreamAlive() {}

    suspend fun setShootMode(mode: ShootMode): Boolean = false
    suspend fun setExposureMode(mode: ExposureMode)
    suspend fun setShutterSpeed(value: String)
    suspend fun setFNumber(value: String)
    suspend fun setIso(value: String)
    suspend fun setEv(value: String)
    suspend fun setFocusMode(mode: FocusMode)
    suspend fun setTouchAf(normX: Float, normY: Float)
    suspend fun setHalfPress(active: Boolean)
    suspend fun triggerRefocus(): Boolean = false
    suspend fun setWhiteBalance(mode: String) {}
    suspend fun setDriveMode(mode: String) {}
    suspend fun setSelfTimer(seconds: Int) {}
    suspend fun setMeteringMode(mode: MeteringMode): Boolean = false
    suspend fun zoomStep(directionIn: Boolean)
    suspend fun pullFocus(step: Int)
    suspend fun toggleMovieRec()
    suspend fun actTakePicture()
    suspend fun listCameraSdMedia(): CameraSdScanResult = CameraSdScanResult(
        items = emptyList(),
        supported = false,
        message = "Kamera-Dateitransfer im aktuellen Modus nicht verfügbar.",
    )
    suspend fun downloadCameraSdMedia(item: CameraSdMediaItem, onProgress: (Int) -> Unit = {}): ByteArray? = null
    suspend fun downloadCameraSdMediaToFile(
        item: CameraSdMediaItem,
        destFile: java.io.File,
        onProgress: (Int) -> Unit = {},
    ): Boolean {
        val bytes = downloadCameraSdMedia(item, onProgress) ?: return false
        if (bytes.isEmpty()) return false
        return runCatching {
            destFile.writeBytes(bytes)
            true
        }.getOrDefault(false)
    }
}

class TransportManager(
    private val wifiTransport: CameraTransport,
    private val usbTransport: CameraTransport,
    private val demoTransport: CameraTransport,
    private val hasUsbCameraAttached: () -> Boolean = { false },
    private val describeUsbCamera: () -> String? = { null },
    private val hasCameraWifiHint: () -> Boolean = { false },
) {
    private var active: CameraTransport = demoTransport
    private var lastMode: TransportMode? = null
    private var lastIp: String = ""

    fun current(): CameraTransport = active

    fun detectMediumSummary(): String {
        val usbDesc = describeUsbCamera()
        val wifiActive = hasCameraWifiHint()
        return when {
            usbDesc != null && wifiActive -> "USB erkannt ($usbDesc) · Kamera-WLAN aktiv"
            usbDesc != null -> "USB-OTG erkannt ($usbDesc)"
            wifiActive -> "Kamera-WLAN erkannt (kein USB-Kabel)"
            else -> "Kein USB-Kabel · Prüfe Kamera-WLAN"
        }
    }

    suspend fun connect(
        mode: TransportMode,
        cameraIp: String,
        forceReconnect: Boolean = false,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): CameraTransport {
        val usbAttachedNow = hasUsbCameraAttached()

        // Bestehende aktive Kamera-Verbindung beim kurzen Fensterwechsel NICHT trennen!
        // Ausnahme: Im AUTO-Modus auf Demo oder WLAN, wenn plötzlich ein Sony USB-Kabel erkannt wird -> sofort auf USB wechseln.
        if (!forceReconnect && lastMode == mode && lastIp == cameraIp && active.state.value.connected) {
            if (mode == TransportMode.WIFI && active.kind == ActiveTransportKind.WIFI) {
                active.ensureStreamAlive()
                return active
            }
            if (mode == TransportMode.USB && active.kind == ActiveTransportKind.USB && usbAttachedNow) {
                active.ensureStreamAlive()
                return active
            }
            if (mode == TransportMode.AUTO) {
                if (active.kind == ActiveTransportKind.USB && usbAttachedNow) {
                    active.ensureStreamAlive()
                    return active
                }
                if (active.kind == ActiveTransportKind.WIFI && !usbAttachedNow) {
                    active.ensureStreamAlive()
                    return active
                }
            }
            if (mode == TransportMode.DEMO && active.kind == ActiveTransportKind.DEMO) {
                return active
            }
        }

        active.disconnect()
        lastMode = mode
        lastIp = cameraIp

        return when (mode) {
            TransportMode.WIFI -> {
                active = wifiTransport
                wifiTransport.connect(cameraIp, onLog)
                wifiTransport
            }
            TransportMode.USB -> {
                active = usbTransport
                usbTransport.connect(cameraIp, onLog)
                usbTransport
            }
            TransportMode.DEMO -> {
                active = demoTransport
                demoTransport.connect(cameraIp, onLog)
                demoTransport
            }
            TransportMode.AUTO -> {
                val summary = detectMediumSummary()
                onLog(LogTag.SYS, "Auto-Erkennung: $summary", false)

                if (usbAttachedNow) {
                    // USB-Kabel ist physisch angeschlossen -> USB hat Priorität und wartet auf System-Berechtigung!
                    active = usbTransport
                    if (usbTransport.connect(cameraIp, onLog)) {
                        return usbTransport
                    }
                    if (usbTransport.state.value.statusText.contains("USB-MTP", ignoreCase = true)) {
                        return usbTransport
                    }
                    onLog(LogTag.SYS, "USB-Verbindung nicht erfolgreich – prüfe Sony WLAN als Ausweichmedium…", false)
                }

                active = wifiTransport
                if (wifiTransport.connect(cameraIp, onLog)) {
                    wifiTransport
                } else {
                    onLog(LogTag.SYS, "Keine ILCE-6600 per USB oder WLAN erreichbar – aktiviere Demo-Generator.", false)
                    active = demoTransport
                    demoTransport.connect(cameraIp, onLog)
                    demoTransport
                }
            }
        }
    }
}
