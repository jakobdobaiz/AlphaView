package de.alphaview.monitor

import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import de.alphaview.monitor.data.PhotoCacheRepository
import de.alphaview.monitor.data.ProtocolPdfExporter
import de.alphaview.monitor.data.SettingsRepository
import de.alphaview.monitor.model.DiagnosticLog
import de.alphaview.monitor.model.ExposureParam
import de.alphaview.monitor.model.GalleryViewMode
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.LogTag
import de.alphaview.monitor.model.TransportMode
import de.alphaview.monitor.model.UserSettings
import de.alphaview.monitor.transport.TransportManager
import de.alphaview.monitor.transport.demo.DemoCameraTransport
import de.alphaview.monitor.transport.usb.SonyUsbTransport
import de.alphaview.monitor.transport.wifi.SonyWifiTransport
import de.alphaview.monitor.ui.AlphaViewScreen
import de.alphaview.monitor.ui.ConnectAndSettingsDialog
import de.alphaview.monitor.ui.GalleryBrowserSheet
import de.alphaview.monitor.ui.theme.AlphaViewTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var settingsRepo: SettingsRepository
    private lateinit var photoRepo: PhotoCacheRepository
    private lateinit var pdfExporter: ProtocolPdfExporter
    private lateinit var transportManager: TransportManager
    private val usbAttachTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Echter Android Immersive Fullscreen Mode + Pixel 7a Display-Cutout-sicher
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        enableImmersiveMode()

        settingsRepo = SettingsRepository(applicationContext)
        photoRepo = PhotoCacheRepository(applicationContext)
        pdfExporter = ProtocolPdfExporter(applicationContext)
        val wifiTransport = SonyWifiTransport(applicationContext, photoRepo)
        transportManager = TransportManager(
            wifiTransport = wifiTransport,
            usbTransport = SonyUsbTransport(applicationContext),
            demoTransport = DemoCameraTransport(photoRepo),
        )

        setContent {
            val settings by settingsRepo.settingsFlow.collectAsState(initial = UserSettings())
            val photos by photoRepo.photos.collectAsState()
            val scope = rememberCoroutineScope()
            val snackbarHostState = remember { SnackbarHostState() }
            val logs = remember { mutableStateListOf<DiagnosticLog>() }

            var activeTransport by remember { mutableStateOf(transportManager.current()) }
            val cameraState by activeTransport.state.collectAsState()
            var latestFrame by remember { mutableStateOf<LiveViewFrame?>(null) }
            var showGallery by remember { mutableStateOf(false) }
            var showSettings by remember { mutableStateOf(false) }
            var galleryViewMode by remember { mutableStateOf(GalleryViewMode.GRID) }
            var reconnectTick by remember { mutableIntStateOf(0) }
            val externalUsbTick by usbAttachTick

            fun appendLog(tag: LogTag, message: String, isError: Boolean) {
                scope.launch(Dispatchers.Main) {
                    val time = SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(Date())
                    logs.add(0, DiagnosticLog(time = time, tag = tag, message = message, isError = isError))
                    if (logs.size > 120) logs.removeAt(logs.lastIndex)
                }
            }

            // FLAG_KEEP_SCREEN_ON bei aktiver Kamera-Verbindung
            LaunchedEffect(cameraState.connected) {
                if (cameraState.connected) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            LaunchedEffect(
                settings.transportMode,
                settings.cameraIp,
                settings.wifiSsid,
                settings.wifiPassword,
                reconnectTick,
                externalUsbTick,
            ) {
                wifiTransport.configureWifiCredentials(settings.wifiSsid, settings.wifiPassword)
                activeTransport = transportManager.connect(
                    mode = settings.transportMode,
                    cameraIp = settings.cameraIp,
                    onLog = ::appendLog,
                )
            }

            LaunchedEffect(activeTransport) {
                activeTransport.liveViewFrames.collect { frame ->
                    latestFrame = frame
                }
            }

            AlphaViewTheme(themeMode = settings.theme) {
                when {
                    showGallery -> {
                        GalleryBrowserSheet(
                            photos = photos,
                            viewMode = galleryViewMode,
                            onChangeViewMode = { galleryViewMode = it },
                            onSaveHq = { photo ->
                                scope.launch {
                                    val ok = photoRepo.saveOriginalToMediaStore(photo)
                                    snackbarHostState.showSnackbar(
                                        if (ok) "Original-HQ in Pictures/AlphaView gespeichert"
                                        else "Speichern fehlgeschlagen"
                                    )
                                }
                            },
                            onDeletePhoto = { photoRepo.deletePhoto(it) },
                            onClose = { showGallery = false },
                        )
                    }
                    showSettings -> {
                        ConnectAndSettingsDialog(
                            cameraState = cameraState,
                            settings = settings,
                            logs = logs,
                            onQuickConnectWifi = { ssid, password, ip ->
                                scope.launch {
                                    settingsRepo.update {
                                        it.copy(
                                            transportMode = TransportMode.WIFI,
                                            wifiSsid = ssid.ifBlank { "DIRECT-3KE1:ILCE-6600" },
                                            wifiPassword = password,
                                            cameraIp = ip.ifBlank { "192.168.122.1" },
                                        )
                                    }
                                    reconnectTick++
                                }
                            },
                            onSelectTransport = { mode ->
                                scope.launch {
                                    settingsRepo.update { it.copy(transportMode = mode) }
                                    reconnectTick++
                                }
                            },
                            onSelectTheme = { theme ->
                                scope.launch { settingsRepo.update { it.copy(theme = theme) } }
                            },
                            onSelectRailSide = { side ->
                                scope.launch { settingsRepo.update { it.copy(railSide = side) } }
                            },
                            onExportPdf = {
                                scope.launch {
                                    val result = pdfExporter.exportAndBuildShareIntent(
                                        cameraState = cameraState,
                                        settings = settings,
                                        logs = logs.toList(),
                                    )
                                    val info = if (result.savedToDownloads) {
                                        "PDF gespeichert: Downloads/AlphaView/${result.filename}"
                                    } else {
                                        "PDF bereit zum Teilen: ${result.filename}"
                                    }
                                    snackbarHostState.showSnackbar(info)
                                    result.shareIntent?.let { share ->
                                        runCatching {
                                            startActivity(Intent.createChooser(share, "AlphaView Protokoll teilen"))
                                        }
                                    }
                                }
                            },
                            onClearLogs = { logs.clear() },
                            onClose = { showSettings = false },
                        )
                    }
                    else -> {
                        AlphaViewScreen(
                            cameraState = cameraState,
                            settings = settings,
                            currentFrame = latestFrame,
                            photoCount = photos.size,
                            snackbarHostState = snackbarHostState,
                            onToggleRec = { scope.launch { activeTransport.toggleMovieRec() } },
                            onTakePhoto = {
                                scope.launch {
                                    activeTransport.actTakePicture()
                                    snackbarHostState.showSnackbar("Foto ausgelöst – HQ-Transfer aktiv")
                                }
                            },
                            onSelectExposureValue = { param, value ->
                                scope.launch {
                                    when (param) {
                                        ExposureParam.SHUTTER -> activeTransport.setShutterSpeed(value)
                                        ExposureParam.APERTURE -> activeTransport.setFNumber(value)
                                        ExposureParam.ISO -> activeTransport.setIso(value)
                                        ExposureParam.EV -> activeTransport.setEv(value)
                                    }
                                }
                            },
                            onSelectExposureMode = { mode ->
                                scope.launch { activeTransport.setExposureMode(mode) }
                            },
                            onTouchAf = { x, y -> scope.launch { activeTransport.setTouchAf(x, y) } },
                            onTogglePeaking = {
                                scope.launch { settingsRepo.update { it.copy(peakingEnabled = !it.peakingEnabled) } }
                            },
                            onToggleZebra = {
                                scope.launch { settingsRepo.update { it.copy(zebraEnabled = !it.zebraEnabled) } }
                            },
                            onToggleMirror = {
                                scope.launch { settingsRepo.update { it.copy(mirrorEnabled = !it.mirrorEnabled) } }
                            },
                            onToggleLoupe = {
                                scope.launch { settingsRepo.update { it.copy(loupeEnabled = !it.loupeEnabled) } }
                            },
                            onOpenGallery = { showGallery = true },
                            onOpenSettings = { showSettings = true },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            usbAttachTick.intValue++
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveMode()
    }

    private fun enableImmersiveMode() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
