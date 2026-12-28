package de.alphaview.monitor

import android.app.Application
import de.alphaview.monitor.data.AppUpdateManager
import de.alphaview.monitor.data.CameraSdGalleryManager
import de.alphaview.monitor.data.PhotoCacheRepository
import de.alphaview.monitor.data.ProtocolPdfExporter
import de.alphaview.monitor.data.SettingsRepository
import de.alphaview.monitor.data.VideoClipRepository
import de.alphaview.monitor.model.DiagnosticLog
import de.alphaview.monitor.model.LogTag
import de.alphaview.monitor.transport.TransportManager
import de.alphaview.monitor.transport.demo.DemoCameraTransport
import de.alphaview.monitor.transport.usb.SonyUsbTransport
import de.alphaview.monitor.transport.wifi.SonyWifiTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Prozessweiter Halter für Kamera-Transport, Foto- & Video-Cache und Diagnoseprotokoll.
 * Dadurch bleibt die Verbindung zur Sony ILCE-6600 auch bei kurzen Fensterwechseln
 * oder Activity-Neustarts (z. B. beim Drehen oder Teilen) stabil erhalten.
 */
class AlphaViewApplication : Application() {

    lateinit var settingsRepo: SettingsRepository
        private set
    lateinit var photoRepo: PhotoCacheRepository
        private set
    lateinit var videoRepo: VideoClipRepository
        private set
    lateinit var pdfExporter: ProtocolPdfExporter
        private set
    lateinit var appUpdateManager: AppUpdateManager
        private set
    lateinit var wifiTransport: SonyWifiTransport
        private set
    lateinit var usbTransport: SonyUsbTransport
        private set
    lateinit var sdGalleryManager: CameraSdGalleryManager
        private set
    lateinit var transportManager: TransportManager
        private set

    private val _logs = MutableStateFlow<List<DiagnosticLog>>(emptyList())
    val logs: StateFlow<List<DiagnosticLog>> = _logs.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        settingsRepo = SettingsRepository(applicationContext)
        photoRepo = PhotoCacheRepository(applicationContext)
        videoRepo = VideoClipRepository(applicationContext)
        pdfExporter = ProtocolPdfExporter(applicationContext)
        appUpdateManager = AppUpdateManager(applicationContext)
        wifiTransport = SonyWifiTransport(applicationContext, photoRepo)
        usbTransport = SonyUsbTransport(applicationContext, photoRepo)
        sdGalleryManager = CameraSdGalleryManager(
            context = applicationContext,
            usbTransport = usbTransport,
            wifiTransport = wifiTransport,
        )
        usbTransport.onBeforeOpenUsb = { sdGalleryManager.closeUsbMtpSession() }
        transportManager = TransportManager(
            wifiTransport = wifiTransport,
            usbTransport = usbTransport,
            demoTransport = DemoCameraTransport(photoRepo),
            hasUsbCameraAttached = { usbTransport.hasSonyUsbDeviceAttached() },
            describeUsbCamera = { usbTransport.describeAttachedUsbDevice() },
            hasCameraWifiHint = { wifiTransport.hasExistingCameraWifi() },
        )
    }

    fun appendLog(tag: LogTag, message: String, isError: Boolean) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(Date())
        val entry = DiagnosticLog(time = time, tag = tag, message = message, isError = isError)
        _logs.value = (listOf(entry) + _logs.value).take(140)
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}
