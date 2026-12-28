package de.alphaview.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.alphaview.monitor.data.AppUpdateCheckResult
import de.alphaview.monitor.data.AppUpdateInfo
import de.alphaview.monitor.model.ActiveTransportKind
import de.alphaview.monitor.model.ExposureParam
import de.alphaview.monitor.model.FocusMode
import de.alphaview.monitor.model.GalleryViewMode
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.MeteringMode
import de.alphaview.monitor.model.OverlaySettings
import de.alphaview.monitor.model.RecordingState
import de.alphaview.monitor.model.ShootMode
import de.alphaview.monitor.model.ShootModeOverride
import de.alphaview.monitor.model.ToastBannerState
import de.alphaview.monitor.model.ToastKind
import de.alphaview.monitor.model.TransportMode
import de.alphaview.monitor.model.UserSettings
import de.alphaview.monitor.service.CameraConnectionService
import de.alphaview.monitor.transport.usb.SonyUsbTransport
import de.alphaview.monitor.transport.wifi.CaptureEvent
import de.alphaview.monitor.ui.AlphaViewScreen
import de.alphaview.monitor.ui.ConnectAndSettingsDialog
import de.alphaview.monitor.ui.GalleryBrowserSheet
import de.alphaview.monitor.ui.theme.AlphaViewTheme
import de.alphaview.monitor.ui.theme.SignalRecRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val usbAttachTick = mutableIntStateOf(0)
    private val usbDetachTick = mutableIntStateOf(0)
    private var lastUsbAttachAtMs: Long = 0L
    private var usbHotplugReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        enableImmersiveMode()

        registerUsbHotplugReceiver()

        val app = application as AlphaViewApplication
        val settingsRepo = app.settingsRepo
        val photoRepo = app.photoRepo
        val videoRepo = app.videoRepo
        val pdfExporter = app.pdfExporter
        val appUpdateManager = app.appUpdateManager
        val wifiTransport = app.wifiTransport
        val usbTransport = app.usbTransport
        val sdGalleryManager = app.sdGalleryManager
        val transportManager = app.transportManager

        setContent {
            val settings by settingsRepo.settingsFlow.collectAsState(initial = UserSettings())
            val photos by photoRepo.photos.collectAsState()
            val videos by videoRepo.clips.collectAsState()
            val logs by app.logs.collectAsState()
            val scope = rememberCoroutineScope()
            val lifecycleOwner = LocalLifecycleOwner.current

            var activeTransport by remember { mutableStateOf(transportManager.current()) }
            val cameraState by activeTransport.state.collectAsState()
            var latestFrame by remember { mutableStateOf<LiveViewFrame?>(null) }
            val latestRecordProxy by rememberUpdatedState(settings.recordProxyVideo)
            val latestRecState by rememberUpdatedState(cameraState.recordingState)

            var showGallery by remember { mutableStateOf(false) }
            var galleryInitialTab by remember { mutableIntStateOf(0) }
            var showSettings by remember { mutableStateOf(false) }
            var cleanMode by remember { mutableStateOf(false) }
            var showExposurePanel by remember { mutableStateOf(false) }
            var showExitConfirm by remember { mutableStateOf(false) }
            var exportingPdf by remember { mutableStateOf(false) }
            var updateChecking by remember { mutableStateOf(false) }
            var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
            var updateStatusText by remember { mutableStateOf<String?>(null) }
            var updateDownloadProgress by remember { mutableStateOf<Int?>(null) }
            var pendingUpdateApk by remember { mutableStateOf<File?>(null) }
            var galleryViewMode by remember { mutableStateOf(GalleryViewMode.GRID) }
            var reconnectTick by remember { mutableIntStateOf(0) }
            var forceReconnectNext by remember { mutableStateOf(false) }
            var shutterFlashTick by remember { mutableIntStateOf(0) }
            val externalUsbAttachTick by usbAttachTick
            val externalUsbDetachTick by usbDetachTick
            val latestTransportMode by rememberUpdatedState(settings.transportMode)

            var toastState by remember { mutableStateOf<ToastBannerState?>(null) }

            fun showToast(
                text: String,
                kind: ToastKind = ToastKind.INFO,
                previewFile: File? = null,
            ) {
                toastState = ToastBannerState(
                    id = System.nanoTime(),
                    text = text,
                    kind = kind,
                    previewFile = previewFile,
                )
            }

            // Automatisches Ausblenden des Banners (auch kurze Schutzzeit bei LOADING, bleibt nie ewig hängen!)
            LaunchedEffect(toastState?.id) {
                val current = toastState ?: return@LaunchedEffect
                val timeoutMs = when (current.kind) {
                    ToastKind.LOADING -> 10000L
                    ToastKind.SUCCESS -> 3200L
                    else -> 3600L
                }
                delay(timeoutMs)
                if (toastState?.id == current.id) {
                    toastState = null
                }
            }

            // Postview-Transferqualität (Schnell 2 MP vs. Original 24 MP) an Kamera-Transport übergeben
            LaunchedEffect(settings.postviewQuality) {
                wifiTransport.configurePostviewQuality(settings.postviewQuality)
            }

            // Stiller Update-Check beim App-Start (wenn GitHub-Repo im Build hinterlegt ist)
            LaunchedEffect(Unit) {
                if (appUpdateManager.configuredRepo().isNotBlank()) {
                    when (val res = appUpdateManager.checkForUpdate()) {
                        is AppUpdateCheckResult.UpdateAvailable -> {
                            availableUpdate = res.info
                            updateStatusText = "Neue Version ${res.info.versionName} bereit zum Installieren."
                            showToast(
                                text = "Update ${res.info.versionName} verfügbar · unter Setup installieren",
                                kind = ToastKind.INFO,
                            )
                        }
                        is AppUpdateCheckResult.UpToDate -> {
                            updateStatusText = "Du nutzt bereits die neueste Version (${res.currentVersionName})."
                        }
                        is AppUpdateCheckResult.Error -> Unit
                    }
                }
            }

            // Rückkehr aus anderem Fenster -> LiveView & WLAN-Bindung sofort prüfen + ggf. ausstehendes Update starten!
            DisposableEffect(lifecycleOwner, activeTransport) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        scope.launch { activeTransport.ensureStreamAlive() }
                        val pendingApk = pendingUpdateApk
                        if (pendingApk != null && pendingApk.exists() && appUpdateManager.canInstallPackages()) {
                            pendingUpdateApk = null
                            runCatching {
                                startActivity(appUpdateManager.buildInstallIntent(pendingApk))
                            }
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            // FLAG_KEEP_SCREEN_ON + Foreground Service bei echter Kamera-Verbindung
            LaunchedEffect(cameraState.connected, cameraState.activeTransport) {
                if (cameraState.connected) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                val isRealCamera = cameraState.connected &&
                    (cameraState.activeTransport == ActiveTransportKind.WIFI ||
                        cameraState.activeTransport == ActiveTransportKind.USB)
                if (isRealCamera) {
                    CameraConnectionService.start(applicationContext, cameraState.statusText)
                } else {
                    CameraConnectionService.stop(applicationContext)
                }
            }

            // Sofortige Bild-Vorschau oder klare Fehlermeldung nach Auslösen (WLAN & USB)
            LaunchedEffect(wifiTransport) {
                wifiTransport.captureEvents.collect { event ->
                    when (event) {
                        is CaptureEvent.PhotoReady -> {
                            val kb = (event.photo.hqSizeBytes / 1024L).coerceAtLeast(1L)
                            showToast(
                                text = "Foto bereit ($kb KB) · Tippen für Galerie",
                                kind = ToastKind.SUCCESS,
                                previewFile = event.photo.thumbFile,
                            )
                        }
                        is CaptureEvent.CaptureError -> {
                            showToast(event.message, ToastKind.ERROR)
                        }
                    }
                }
            }

            LaunchedEffect(usbTransport) {
                usbTransport.captureEvents.collect { event ->
                    when (event) {
                        is CaptureEvent.PhotoReady -> {
                            val kb = (event.photo.hqSizeBytes / 1024L).coerceAtLeast(1L)
                            showToast(
                                text = "USB-Foto bereit ($kb KB) · Tippen für Galerie",
                                kind = ToastKind.SUCCESS,
                                previewFile = event.photo.thumbFile,
                            )
                        }
                        is CaptureEvent.CaptureError -> {
                            showToast(event.message, ToastKind.ERROR)
                        }
                    }
                }
            }

            // Automatische Erkennung: Kamera steckt per USB im MTP-Modus -> sofort komplette Kamera-SD öffnen!
            var sdAutoScanTick by remember { mutableIntStateOf(0) }
            LaunchedEffect(usbTransport) {
                usbTransport.mtpGalleryDetected.collect { deviceName ->
                    showSettings = false
                    galleryInitialTab = 2
                    sdAutoScanTick++
                    showGallery = true
                    showToast("USB-MTP ($deviceName) erkannt – öffne Kamera-SD…", ToastKind.SUCCESS)
                }
            }

            // USB-Kabel im laufenden Betrieb angesteckt -> in AUTO/USB sofort wechseln (aber laufende USB-Verbindung nicht unterbrechen!)
            LaunchedEffect(externalUsbAttachTick) {
                if (externalUsbAttachTick == 0) return@LaunchedEffect
                if (activeTransport.kind == ActiveTransportKind.USB && cameraState.connected) {
                    return@LaunchedEffect
                }
                if (latestTransportMode == TransportMode.AUTO || latestTransportMode == TransportMode.USB) {
                    showToast("Sony Kamera per USB erkannt – verbinde…", ToastKind.LOADING)
                    forceReconnectNext = true
                    reconnectTick++
                } else {
                    showToast("Sony USB-Kabel erkannt – für USB auf Auto oder USB wechseln", ToastKind.INFO)
                }
            }

            // USB-Kabel abgezogen -> Verbindung sauber trennen und in AUTO auf WLAN/Demo ausweichen
            LaunchedEffect(externalUsbDetachTick) {
                if (externalUsbDetachTick == 0) return@LaunchedEffect
                if (activeTransport.kind == ActiveTransportKind.USB) {
                    showToast("USB-Kabel getrennt – prüfe Alternative…", ToastKind.INFO)
                    forceReconnectNext = true
                    reconnectTick++
                }
            }

            LaunchedEffect(
                settings.transportMode,
                settings.cameraIp,
                settings.wifiSsid,
                settings.wifiPassword,
                reconnectTick,
            ) {
                wifiTransport.configureWifiCredentials(settings.wifiSsid, settings.wifiPassword)
                val force = forceReconnectNext
                forceReconnectNext = false
                activeTransport = transportManager.connect(
                    mode = settings.transportMode,
                    cameraIp = settings.cameraIp,
                    forceReconnect = force,
                    onLog = app::appendLog,
                )
            }

            LaunchedEffect(settings.releasePriorityFallback) {
                wifiTransport.configureReleasePriorityFallback(settings.releasePriorityFallback)
            }

            // Automatische 30-fps Video-Clip-Aufnahme (720p / 1080p / 1080p HQ) während bestätigter Kamera-Videoaufnahme
            var proxyRecordingActive by remember { mutableStateOf(false) }
            LaunchedEffect(cameraState.recordingState, settings.recordProxyVideo, settings.videoProxyQuality) {
                val shouldRecord = cameraState.recordingState == RecordingState.RECORDING && settings.recordProxyVideo
                if (shouldRecord && !proxyRecordingActive) {
                    val q = settings.videoProxyQuality
                    val started = withContext(Dispatchers.Default) { videoRepo.startProxyRecording(q) }
                    proxyRecordingActive = started
                } else if (!shouldRecord && proxyRecordingActive) {
                    proxyRecordingActive = false
                    val savedClip = videoRepo.stopAndSaveProxyRecording()
                    if (savedClip != null) {
                        val mb = savedClip.sizeBytes / (1024f * 1024f)
                        showToast(
                            text = "${savedClip.qualityLabel} bereit (${"%.1f".format(mb)} MB) · Tippen für Galerie",
                            kind = ToastKind.SUCCESS,
                            previewFile = savedClip.thumbFile,
                        )
                    }
                }
            }

            LaunchedEffect(activeTransport) {
                activeTransport.liveViewFrames.collect { frame ->
                    latestFrame = frame
                    if (latestRecState == RecordingState.RECORDING && latestRecordProxy) {
                        // O(1) nicht-blockierend – bremst LiveView-FPS niemals aus!
                        videoRepo.submitLiveViewFrame(frame.bitmap)
                    }
                }
            }

            // System-Zurück-Button auf dem Hauptbildschirm
            BackHandler(enabled = !showGallery && !showSettings) {
                when {
                    cleanMode -> cleanMode = false
                    showExposurePanel -> showExposurePanel = false
                    else -> showExitConfirm = true
                }
            }

            AlphaViewTheme(themeMode = settings.theme) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        showGallery -> {
                            GalleryBrowserSheet(
                                photos = photos,
                                videos = videos,
                                viewMode = galleryViewMode,
                                initialTab = galleryInitialTab,
                                sdAutoScanTick = sdAutoScanTick,
                                onChangeViewMode = { galleryViewMode = it },
                                onSaveHq = { photo ->
                                    scope.launch {
                                        showToast("Speichere Foto…", ToastKind.LOADING)
                                        val ok = photoRepo.saveOriginalToMediaStore(photo)
                                        showToast(
                                            if (ok) "Bild in Bilder/AlphaView gespeichert" else "Speichern fehlgeschlagen",
                                            if (ok) ToastKind.SUCCESS else ToastKind.ERROR,
                                            previewFile = if (ok) photo.thumbFile else null,
                                        )
                                    }
                                },
                                onSaveMultipleHq = { selectedList ->
                                    scope.launch {
                                        showToast("Speichere ${selectedList.size} Bilder…", ToastKind.LOADING)
                                        val saved = photoRepo.saveMultipleToMediaStore(selectedList)
                                        showToast(
                                            if (saved == selectedList.size) "$saved Bilder in Bilder/AlphaView gespeichert"
                                            else "$saved von ${selectedList.size} Bildern gespeichert",
                                            if (saved > 0) ToastKind.SUCCESS else ToastKind.ERROR,
                                        )
                                    }
                                },
                                onShareMultiple = { selectedList ->
                                    val intent = photoRepo.buildMultiShareIntent(selectedList)
                                    if (intent != null) {
                                        runCatching {
                                            startActivity(Intent.createChooser(intent, "AlphaView Fotos teilen"))
                                        }
                                    } else {
                                        showToast("Keine Bilder zum Teilen gefunden", ToastKind.ERROR)
                                    }
                                },
                                onDeletePhoto = {
                                    photoRepo.deletePhoto(it)
                                    showToast("Bild aus Zwischenspeicher entfernt", ToastKind.INFO)
                                },
                                onDeleteMultiple = { ids ->
                                    photoRepo.deletePhotos(ids)
                                    showToast("${ids.size} Bilder entfernt", ToastKind.INFO)
                                },
                                onSaveVideo = { clip ->
                                    scope.launch {
                                        showToast("Speichere Video…", ToastKind.LOADING)
                                        val ok = videoRepo.saveClipToMediaStore(clip)
                                        showToast(
                                            if (ok) "Video in Filme/AlphaView gespeichert" else "Video-Speichern fehlgeschlagen",
                                            if (ok) ToastKind.SUCCESS else ToastKind.ERROR,
                                            previewFile = if (ok) clip.thumbFile else null,
                                        )
                                    }
                                },
                                onShareVideo = { clip ->
                                    val intent = videoRepo.buildShareClipIntent(clip)
                                    if (intent != null) {
                                        runCatching {
                                            startActivity(Intent.createChooser(intent, "AlphaView Video teilen"))
                                        }
                                    } else {
                                        showToast("Video zum Teilen nicht gefunden", ToastKind.ERROR)
                                    }
                                },
                                onDeleteVideo = { clipId ->
                                    videoRepo.deleteClip(clipId)
                                    showToast("Video-Clip entfernt", ToastKind.INFO)
                                },
                                onScanCameraSd = {
                                    sdGalleryManager.scanFullSdCard(
                                        wifiSsid = settings.wifiSsid,
                                        wifiPassword = settings.wifiPassword,
                                        cameraIp = settings.cameraIp,
                                        onLog = app::appendLog,
                                    )
                                },
                                onLoadCameraSdThumbnail = { sdItem ->
                                    sdGalleryManager.loadThumbnailBitmap(sdItem)
                                },
                                onDownloadCameraSdItem = { sdItem, autoSaveToGallery, onProg ->
                                    showToast("Übertrage ${sdItem.title}…", ToastKind.LOADING)
                                    val isRaw = sdItem.fileExt.equals("ARW", ignoreCase = true) ||
                                        sdItem.fileExt.equals("DNG", ignoreCase = true)
                                    when {
                                        sdItem.kind == "movie" -> {
                                            val destFile = videoRepo.createTempCameraVideoFile()
                                            val ok = sdGalleryManager.downloadToFile(
                                                item = sdItem,
                                                destFile = destFile,
                                                onProgress = onProg,
                                                onLog = app::appendLog,
                                            )
                                            if (!ok) {
                                                showToast("HQ-Transfer abgebrochen oder fehlgeschlagen", ToastKind.ERROR)
                                                false
                                            } else {
                                                val clip = videoRepo.ingestExternalCameraVideoFile(destFile, sdItem.title)
                                                if (clip != null) {
                                                    if (autoSaveToGallery) {
                                                        videoRepo.saveClipToMediaStore(clip)
                                                    }
                                                    showToast(
                                                        if (autoSaveToGallery) "Gespeichert: ${clip.qualityLabel}" else "Bereit: ${clip.qualityLabel}",
                                                        ToastKind.SUCCESS,
                                                        clip.thumbFile,
                                                    )
                                                    true
                                                } else {
                                                    showToast("Video konnte nicht importiert werden", ToastKind.ERROR)
                                                    false
                                                }
                                            }
                                        }
                                        isRaw -> {
                                            val rawTmp = File(cacheDir, "raw_dl_${System.nanoTime()}.${sdItem.fileExt.lowercase()}")
                                            try {
                                                val ok = sdGalleryManager.downloadToFile(
                                                    item = sdItem,
                                                    destFile = rawTmp,
                                                    onProgress = onProg,
                                                    onLog = app::appendLog,
                                                )
                                                if (!ok) {
                                                    showToast("RAW-Download fehlgeschlagen", ToastKind.ERROR)
                                                    false
                                                } else {
                                                    val saved = photoRepo.saveRawFileToDownloads(rawTmp, sdItem.title)
                                                    showToast(
                                                        if (saved) "RAW gespeichert: Downloads/AlphaView/${sdItem.title}" else "RAW-Speichern fehlgeschlagen",
                                                        if (saved) ToastKind.SUCCESS else ToastKind.ERROR,
                                                    )
                                                    saved
                                                }
                                            } finally {
                                                runCatching { rawTmp.delete() }
                                            }
                                        }
                                        else -> {
                                            val bytes = sdGalleryManager.downloadToBytes(
                                                item = sdItem,
                                                onProgress = onProg,
                                                onLog = app::appendLog,
                                            )
                                            if (bytes == null || bytes.isEmpty()) {
                                                showToast("Download von Kamera fehlgeschlagen", ToastKind.ERROR)
                                                false
                                            } else {
                                                val cached = photoRepo.ingestOriginalHqJpeg(
                                                    originalBytes = bytes,
                                                    shutter = cameraState.shutterSpeed,
                                                    fNumber = cameraState.fNumber,
                                                    iso = cameraState.iso,
                                                    ev = cameraState.ev,
                                                )
                                                if (autoSaveToGallery) {
                                                    photoRepo.saveOriginalToMediaStore(cached)
                                                }
                                                showToast(
                                                    if (autoSaveToGallery) "Original-Foto in Galerie gespeichert" else "Original-Foto geladen",
                                                    ToastKind.SUCCESS,
                                                    cached.thumbFile,
                                                )
                                                true
                                            }
                                        }
                                    }
                                },
                                onClose = {
                                    showGallery = false
                                    galleryInitialTab = 0
                                },
                            )
                        }
                        showSettings -> {
                            val detectedMedium = remember(
                                cameraState.activeTransport,
                                cameraState.connected,
                                externalUsbAttachTick,
                                externalUsbDetachTick,
                                reconnectTick,
                            ) {
                                transportManager.detectMediumSummary()
                            }
                            val usbDeviceDesc = remember(
                                externalUsbAttachTick,
                                externalUsbDetachTick,
                                cameraState.connected,
                                reconnectTick,
                            ) {
                                usbTransport.describeAttachedUsbDevice()
                            }
                            ConnectAndSettingsDialog(
                                cameraState = cameraState,
                                settings = settings,
                                logs = logs,
                                exportingPdf = exportingPdf,
                                detectedMediumSummary = detectedMedium,
                                usbDeviceDescription = usbDeviceDesc,
                                onQuickConnectUsb = {
                                    scope.launch {
                                        showToast("Verbinde per USB-OTG (PC-Fernbedienung)…", ToastKind.LOADING)
                                        settingsRepo.update { it.copy(transportMode = TransportMode.USB) }
                                        forceReconnectNext = true
                                        reconnectTick++
                                    }
                                },
                                onQuickConnectWifi = { ssid, password, ip ->
                                    scope.launch {
                                        showToast("Verbinde mit Kamera-WLAN…", ToastKind.LOADING)
                                        settingsRepo.update {
                                            it.copy(
                                                transportMode = TransportMode.WIFI,
                                                wifiSsid = ssid.trim(),
                                                wifiPassword = password,
                                                cameraIp = ip.ifBlank { "192.168.122.1" },
                                            )
                                        }
                                        forceReconnectNext = true
                                        reconnectTick++
                                    }
                                },
                                onSelectTransport = { mode ->
                                    scope.launch {
                                        settingsRepo.update { it.copy(transportMode = mode) }
                                        forceReconnectNext = true
                                        reconnectTick++
                                    }
                                },
                                onSelectShootModeOverride = { override ->
                                    scope.launch {
                                        settingsRepo.update { it.copy(shootModeOverride = override) }
                                        when (override) {
                                            ShootModeOverride.STILL -> activeTransport.setShootMode(ShootMode.STILL)
                                            ShootModeOverride.MOVIE -> activeTransport.setShootMode(ShootMode.MOVIE)
                                            ShootModeOverride.AUTO -> Unit
                                        }
                                    }
                                },
                                onSelectTheme = { theme ->
                                    scope.launch { settingsRepo.update { it.copy(theme = theme) } }
                                },
                                onSelectRailSide = { side ->
                                    scope.launch { settingsRepo.update { it.copy(railSide = side) } }
                                },
                                onSelectPeakingColor = { color ->
                                    scope.launch { settingsRepo.update { it.copy(peakingColor = color) } }
                                },
                                onSelectPeakingSensitivity = { sens ->
                                    scope.launch { settingsRepo.update { it.copy(peakingSensitivity = sens) } }
                                },
                                onSelectZebraLevel = { level ->
                                    scope.launch { settingsRepo.update { it.copy(zebraLevel = level) } }
                                },
                                onToggleZebraShadows = { enabled ->
                                    scope.launch { settingsRepo.update { it.copy(zebraShadowsEnabled = enabled) } }
                                },
                                onToggleHistogram = { enabled ->
                                    scope.launch { settingsRepo.update { it.copy(histogramEnabled = enabled) } }
                                },
                                onToggleFocusFrames = { enabled ->
                                    scope.launch { settingsRepo.update { it.copy(showCameraFocusFrames = enabled) } }
                                },
                                onToggleProxyVideo = { enabled ->
                                    scope.launch { settingsRepo.update { it.copy(recordProxyVideo = enabled) } }
                                },
                                onSelectVideoProxyQuality = { quality ->
                                    scope.launch { settingsRepo.update { it.copy(videoProxyQuality = quality) } }
                                },
                                onToggleReleasePriorityFallback = { enabled ->
                                    scope.launch { settingsRepo.update { it.copy(releasePriorityFallback = enabled) } }
                                },
                                onUpdateOverlays = { nextOverlays ->
                                    scope.launch { settingsRepo.update { it.copy(overlays = nextOverlays) } }
                                },
                                onSelectPostviewQuality = { quality ->
                                    scope.launch { settingsRepo.update { it.copy(postviewQuality = quality) } }
                                },
                                currentAppVersion = appUpdateManager.currentVersionName(),
                                updateChecking = updateChecking,
                                availableUpdate = availableUpdate,
                                updateStatusText = updateStatusText,
                                updateDownloadProgress = updateDownloadProgress,
                                onCheckAppUpdate = {
                                    if (!updateChecking && updateDownloadProgress == null) {
                                        scope.launch {
                                            updateChecking = true
                                            updateStatusText = "Prüfe GitHub Releases…"
                                            when (val res = appUpdateManager.checkForUpdate()) {
                                                is AppUpdateCheckResult.UpdateAvailable -> {
                                                    availableUpdate = res.info
                                                    updateStatusText = "Neue Version ${res.info.versionName} verfügbar!"
                                                    showToast("Update ${res.info.versionName} gefunden", ToastKind.SUCCESS)
                                                }
                                                is AppUpdateCheckResult.UpToDate -> {
                                                    availableUpdate = null
                                                    updateStatusText = "AlphaView ist aktuell (${res.currentVersionName})."
                                                    showToast("App ist bereits aktuell", ToastKind.SUCCESS)
                                                }
                                                is AppUpdateCheckResult.Error -> {
                                                    updateStatusText = res.message
                                                    showToast(res.message, ToastKind.ERROR)
                                                }
                                            }
                                            updateChecking = false
                                        }
                                    }
                                },
                                onInstallAppUpdate = { info ->
                                    if (updateDownloadProgress == null) {
                                        scope.launch {
                                            updateDownloadProgress = 0
                                            updateStatusText = "Lade ${info.versionName}…"
                                            showToast("Lade Update ${info.versionName}…", ToastKind.LOADING)
                                            val apkFile = appUpdateManager.downloadApk(info) { pct ->
                                                updateDownloadProgress = pct
                                            }
                                            updateDownloadProgress = null
                                            if (apkFile == null || !apkFile.exists()) {
                                                updateStatusText = "Download fehlgeschlagen – Internetverbindung prüfen."
                                                showToast("Update-Download fehlgeschlagen", ToastKind.ERROR)
                                            } else if (!appUpdateManager.canInstallPackages()) {
                                                pendingUpdateApk = apkFile
                                                updateStatusText = "Bitte einmalig „Apps aus dieser Quelle installieren“ erlauben."
                                                showToast("Bitte Installations-Berechtigung für AlphaView erlauben", ToastKind.INFO)
                                                runCatching {
                                                    startActivity(appUpdateManager.buildUnknownSourcesSettingsIntent())
                                                }
                                            } else {
                                                updateStatusText = "Starte Android-Update-Dialog…"
                                                runCatching {
                                                    startActivity(appUpdateManager.buildInstallIntent(apkFile))
                                                }.onFailure {
                                                    updateStatusText = "Installer konnte nicht geöffnet werden."
                                                    showToast("Installer konnte nicht gestartet werden", ToastKind.ERROR)
                                                }
                                            }
                                        }
                                    }
                                },
                                onExportPdf = {
                                    if (!exportingPdf) {
                                        scope.launch {
                                            exportingPdf = true
                                            showToast("Erstelle Diagnose-PDF…", ToastKind.LOADING)
                                            val result = pdfExporter.exportAndBuildShareIntent(
                                                cameraState = cameraState,
                                                settings = settings,
                                                logs = logs,
                                            )
                                            exportingPdf = false
                                            val info = if (result.savedToDownloads) {
                                                "PDF gespeichert: Downloads/AlphaView"
                                            } else {
                                                "PDF bereit zum Teilen"
                                            }
                                            showToast(info, ToastKind.SUCCESS)
                                            result.shareIntent?.let { share ->
                                                runCatching {
                                                    startActivity(Intent.createChooser(share, "AlphaView Protokoll teilen"))
                                                }
                                            }
                                        }
                                    }
                                },
                                onClearLogs = {
                                    app.clearLogs()
                                    showToast("Protokoll geleert", ToastKind.INFO)
                                },
                                onClose = { showSettings = false },
                            )
                        }
                        else -> {
                            AlphaViewScreen(
                                cameraState = cameraState,
                                settings = settings,
                                currentFrame = latestFrame,
                                photoCount = photos.size + videos.size,
                                cleanMode = cleanMode,
                                showExposurePanel = showExposurePanel,
                                shutterFlashTick = shutterFlashTick,
                                onSetCleanMode = { cleanMode = it },
                                onSetShowExposurePanel = { showExposurePanel = it },
                                onToggleRec = { scope.launch { activeTransport.toggleMovieRec() } },
                                onTakePhoto = {
                                    // Sofortiges visuelles Auslöse-Feedback ohne blockierendes Dauer-Ladebanner!
                                    shutterFlashTick++
                                    scope.launch {
                                        activeTransport.actTakePicture()
                                        if (activeTransport.kind == ActiveTransportKind.DEMO) {
                                            val latest = photoRepo.photos.value.firstOrNull()
                                            showToast(
                                                text = "Foto bereit · Tippen für Galerie",
                                                kind = ToastKind.SUCCESS,
                                                previewFile = latest?.thumbFile,
                                            )
                                        }
                                    }
                                },
                                onTriggerRefocus = {
                                    scope.launch {
                                        val ok = activeTransport.triggerRefocus()
                                        if (ok) {
                                            showToast("AF scharfgestellt", ToastKind.SUCCESS)
                                        } else {
                                            showToast("Kein Fokus gefunden – Motiv oder Abstand prüfen", ToastKind.INFO)
                                        }
                                    }
                                },
                                onSelectFocusMode = { mode: FocusMode ->
                                    scope.launch { activeTransport.setFocusMode(mode) }
                                },
                                onSelectWhiteBalance = { wb ->
                                    scope.launch { activeTransport.setWhiteBalance(wb) }
                                },
                                onSelectDriveMode = { drive ->
                                    scope.launch { activeTransport.setDriveMode(drive) }
                                },
                                onSelectSelfTimer = { sec ->
                                    scope.launch { activeTransport.setSelfTimer(sec) }
                                },
                                onSelectMeteringMode = { mode: MeteringMode ->
                                    scope.launch { activeTransport.setMeteringMode(mode) }
                                },
                                onToggleFocusFrames = {
                                    scope.launch { settingsRepo.update { it.copy(showCameraFocusFrames = !it.showCameraFocusFrames) } }
                                },
                                onToggleProxyVideo = {
                                    scope.launch { settingsRepo.update { it.copy(recordProxyVideo = !it.recordProxyVideo) } }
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
                                onTouchAf = { x, y -> scope.launch { activeTransport.setTouchAf(x, y) } },
                                onTogglePeaking = {
                                    scope.launch { settingsRepo.update { it.copy(peakingEnabled = !it.peakingEnabled) } }
                                },
                                onToggleZebra = {
                                    scope.launch { settingsRepo.update { it.copy(zebraEnabled = !it.zebraEnabled) } }
                                },
                                onToggleHistogram = {
                                    scope.launch { settingsRepo.update { it.copy(histogramEnabled = !it.histogramEnabled) } }
                                },
                                onToggleMirror = {
                                    scope.launch { settingsRepo.update { it.copy(mirrorEnabled = !it.mirrorEnabled) } }
                                },
                                onSetLoupeZoom = { zoom ->
                                    val clamped = zoom.coerceIn(1.0f, 4.0f)
                                    scope.launch {
                                        settingsRepo.update {
                                            it.copy(
                                                loupeEnabled = clamped > 1.05f,
                                                loupeZoom = if (clamped > 1.05f) clamped else 1.0f,
                                            )
                                        }
                                    }
                                },
                                onToggleGridQuick = {
                                    scope.launch {
                                        settingsRepo.update { current ->
                                            val next = if (current.overlays.anyEnabled()) {
                                                current.overlays.clearOverlays()
                                            } else {
                                                current.overlays.copy(ruleOfThirds = true)
                                            }
                                            current.copy(overlays = next)
                                        }
                                    }
                                },
                                onUpdateOverlays = { nextOverlays ->
                                    scope.launch { settingsRepo.update { it.copy(overlays = nextOverlays) } }
                                },
                                onOpenGallery = { showGallery = true },
                                onOpenSettings = { showSettings = true },
                            )
                        }
                    }

                    // Globales, animiertes & wegwischbares Banner (mit Mini-Vorschaubild bei neuen Fotos!)
                    SwipeDismissibleToastBanner(
                        toast = toastState,
                        onClickPreview = {
                            toastState = null
                            showSettings = false
                            showGallery = true
                        },
                        onDismiss = { toastState = null },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .systemBarsPadding()
                            .padding(top = 52.dp, start = 16.dp, end = 16.dp),
                    )

                    // Bestätigungsdialog beim Verlassen per Handy-Zurück-Button
                    if (showExitConfirm) {
                        AlertDialog(
                            onDismissRequest = { showExitConfirm = false },
                            shape = RoundedCornerShape(20.dp),
                            title = {
                                Text("AlphaView beenden?", fontWeight = FontWeight.Bold)
                            },
                            text = {
                                Text(
                                    if (cameraState.connected && cameraState.activeTransport != ActiveTransportKind.DEMO) {
                                        "Möchtest du AlphaView wirklich schließen? Die aktive Verbindung zur Sony ILCE-6600 wird dabei getrennt."
                                    } else {
                                        "Möchtest du AlphaView wirklich beenden?"
                                    }
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        showExitConfirm = false
                                        CameraConnectionService.stop(applicationContext)
                                        scope.launch {
                                            activeTransport.disconnect()
                                            finish()
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("Beenden", fontWeight = FontWeight.Bold)
                                }
                            },
                            dismissButton = {
                                OutlinedButton(
                                    onClick = { showExitConfirm = false },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text("Bleiben")
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        usbHotplugReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        usbHotplugReceiver = null
        super.onDestroy()
    }

    private fun notifyUsbAttachedDebounced() {
        val now = System.currentTimeMillis()
        // Verhindert Doppel-Verbindung, wenn Android sowohl onNewIntent als auch BroadcastReceiver innerhalb < 2,5 s auslöst
        if (now - lastUsbAttachAtMs < 2500L) return
        lastUsbAttachAtMs = now
        usbAttachTick.intValue++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            notifyUsbAttachedDebounced()
        }
    }

    private fun registerUsbHotplugReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }
                if (device != null && device.vendorId != SonyUsbTransport.SONY_VENDOR_ID) return
                when (action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> notifyUsbAttachedDebounced()
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                        lastUsbAttachAtMs = 0L
                        usbDetachTick.intValue++
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        usbHotplugReceiver = receiver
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

@Composable
private fun SwipeDismissibleToastBanner(
    toast: ToastBannerState?,
    onClickPreview: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val offsetX = remember(toast?.id) { Animatable(0f) }

    AnimatedVisibility(
        visible = toast != null,
        enter = slideInVertically(tween(180)) { -it } + fadeIn(tween(160)),
        exit = slideOutVertically(tween(160)) { -it } + fadeOut(tween(140)),
        modifier = modifier,
    ) {
        val current = toast ?: return@AnimatedVisibility
        val accentColor = when (current.kind) {
            ToastKind.SUCCESS -> MaterialTheme.colorScheme.primary
            ToastKind.ERROR -> SignalRecRed
            ToastKind.LOADING -> MaterialTheme.colorScheme.primary
            ToastKind.INFO -> MaterialTheme.colorScheme.onSurface
        }
        val thumbBitmap = remember(current.previewFile?.absolutePath) {
            current.previewFile?.takeIf { it.exists() }?.let { file ->
                runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.background,
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .border(1.3.dp, accentColor.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                .then(
                    if (thumbBitmap != null) Modifier.clickable(onClick = onClickPreview) else Modifier
                )
                .pointerInput(current.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (abs(offsetX.value) > 120f) {
                                scope.launch {
                                    val target = if (offsetX.value > 0f) 900f else -900f
                                    offsetX.animateTo(target, tween(140))
                                    onDismiss()
                                }
                            } else {
                                scope.launch {
                                    offsetX.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 500f))
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { offsetX.animateTo(0f, spring()) }
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        scope.launch { offsetX.snapTo(offsetX.value + dragAmount) }
                    }
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (thumbBitmap != null) {
                    Image(
                        bitmap = thumbBitmap,
                        contentDescription = "Aufgenommenes Foto",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                    )
                } else {
                    when (current.kind) {
                        ToastKind.LOADING -> {
                            CircularProgressIndicator(
                                color = accentColor,
                                strokeWidth = 2.2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        ToastKind.SUCCESS -> {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        ToastKind.ERROR -> {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        ToastKind.INFO -> {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                Text(
                    text = current.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Meldung schließen",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
