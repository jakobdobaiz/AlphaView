package de.alphaview.monitor.transport

import de.alphaview.monitor.model.ActiveTransportKind
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.FocusMode
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.LogTag
import de.alphaview.monitor.model.TransportMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface CameraTransport {
    val kind: ActiveTransportKind
    val state: StateFlow<CameraState>
    val liveViewFrames: Flow<LiveViewFrame>

    suspend fun connect(cameraIp: String, onLog: (LogTag, String, Boolean) -> Unit): Boolean
    suspend fun disconnect()

    suspend fun setExposureMode(mode: ExposureMode)
    suspend fun setShutterSpeed(value: String)
    suspend fun setFNumber(value: String)
    suspend fun setIso(value: String)
    suspend fun setEv(value: String)
    suspend fun setFocusMode(mode: FocusMode)
    suspend fun setTouchAf(normX: Float, normY: Float)
    suspend fun setHalfPress(active: Boolean)
    suspend fun zoomStep(directionIn: Boolean)
    suspend fun pullFocus(step: Int)
    suspend fun toggleMovieRec()
    suspend fun actTakePicture()
}

class TransportManager(
    private val wifiTransport: CameraTransport,
    private val usbTransport: CameraTransport,
    private val demoTransport: CameraTransport,
) {
    private var active: CameraTransport = demoTransport

    fun current(): CameraTransport = active

    suspend fun connect(
        mode: TransportMode,
        cameraIp: String,
        onLog: (LogTag, String, Boolean) -> Unit,
    ): CameraTransport {
        active.disconnect()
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
                onLog(LogTag.SYS, "Auto-Verbindung: Prüfe USB-OTG (0x054C), dann Sony WLAN…", false)
                if (usbTransport.connect(cameraIp, onLog)) {
                    active = usbTransport
                } else if (wifiTransport.connect(cameraIp, onLog)) {
                    active = wifiTransport
                } else {
                    onLog(LogTag.SYS, "Keine ILCE-6600 verbunden – aktiviere Demo-Generator.", false)
                    active = demoTransport
                    demoTransport.connect(cameraIp, onLog)
                }
                active
            }
        }
    }
}
