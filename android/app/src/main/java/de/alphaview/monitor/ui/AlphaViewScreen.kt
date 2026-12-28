package de.alphaview.monitor.ui

import android.content.res.Configuration
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CenterFocusWeak
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.alphaview.monitor.gpu.MonitorAgslShaders
import de.alphaview.monitor.model.ActiveTransportKind
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.ExposureParam
import de.alphaview.monitor.model.FocusFrameCategory
import de.alphaview.monitor.model.FocusFrameState
import de.alphaview.monitor.model.FocusLockStatus
import de.alphaview.monitor.model.FocusMode
import de.alphaview.monitor.model.LiveHistogramMetrics
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.MeteringMode
import de.alphaview.monitor.model.OverlaySettings
import de.alphaview.monitor.model.RailSide
import de.alphaview.monitor.model.RecordingState
import de.alphaview.monitor.model.ShootMode
import de.alphaview.monitor.model.ShootModeOverride
import de.alphaview.monitor.model.UserSettings
import de.alphaview.monitor.ui.theme.SignalRecRed
import de.alphaview.monitor.ui.theme.TelemetryTextStyle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class ActiveDockSheet { NONE, EXPOSURE, CAMERA_OPTIONS, LOUPE, OVERLAYS }

@Composable
fun AlphaViewScreen(
    cameraState: CameraState,
    settings: UserSettings,
    currentFrame: LiveViewFrame?,
    photoCount: Int,
    cleanMode: Boolean,
    showExposurePanel: Boolean,
    shutterFlashTick: Int,
    onSetCleanMode: (Boolean) -> Unit,
    onSetShowExposurePanel: (Boolean) -> Unit,
    onToggleRec: () -> Unit,
    onTakePhoto: () -> Unit,
    onTriggerRefocus: () -> Unit,
    onSelectFocusMode: (FocusMode) -> Unit,
    onSelectWhiteBalance: (String) -> Unit,
    onSelectDriveMode: (String) -> Unit,
    onSelectSelfTimer: (Int) -> Unit,
    onSelectMeteringMode: (MeteringMode) -> Unit,
    onToggleFocusFrames: () -> Unit,
    onToggleProxyVideo: () -> Unit,
    onSelectExposureValue: (ExposureParam, String) -> Unit,
    onTouchAf: (Float, Float) -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleMirror: () -> Unit,
    onSetLoupeZoom: (Float) -> Unit,
    onToggleGridQuick: () -> Unit,
    onUpdateOverlays: (OverlaySettings) -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var selectedParam by remember { mutableStateOf(ExposureParam.ISO) }
    var activeSheet by remember { mutableStateOf(ActiveDockSheet.NONE) }

    // Synchronisiert extern gesteuertes showExposurePanel (z. B. BackHandler)
    LaunchedEffect(showExposurePanel) {
        if (showExposurePanel && activeSheet != ActiveDockSheet.EXPOSURE) {
            activeSheet = ActiveDockSheet.EXPOSURE
        } else if (!showExposurePanel && activeSheet == ActiveDockSheet.EXPOSURE) {
            activeSheet = ActiveDockSheet.NONE
        }
    }

    fun setSheet(next: ActiveDockSheet) {
        activeSheet = next
        onSetShowExposurePanel(next == ActiveDockSheet.EXPOSURE)
    }

    fun toggleSheet(target: ActiveDockSheet) {
        setSheet(if (activeSheet == target) ActiveDockSheet.NONE else target)
    }

    val effectiveShootMode = when (settings.shootModeOverride) {
        ShootModeOverride.AUTO -> cameraState.shootMode
        ShootModeOverride.STILL -> ShootMode.STILL
        ShootModeOverride.MOVIE -> ShootMode.MOVIE
    }
    val isVideoPrimary = effectiveShootMode == ShootMode.MOVIE ||
        cameraState.isRecording ||
        cameraState.recordingState != RecordingState.IDLE
    val canRefocus = cameraState.focusMode != FocusMode.MF &&
        (cameraState.activeTransport != ActiveTransportKind.WIFI ||
            !cameraState.wifiCapabilitiesKnown ||
            cameraState.canHalfPress ||
            cameraState.canTouchAf)
    val overlayDragActive = !cleanMode && activeSheet == ActiveDockSheet.OVERLAYS && settings.overlays.anyEnabled()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .displayCutoutPadding()
    ) {
        AnimatedVisibility(
            visible = !cleanMode,
            enter = expandVertically(tween(180)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(180)),
        ) {
            TopTelemetryBar(
                state = cameraState,
                effectiveShootMode = effectiveShootMode,
                shootModeOverridden = settings.shootModeOverride != ShootModeOverride.AUTO,
                isPortrait = !isLandscape,
                exposureOpen = activeSheet == ActiveDockSheet.EXPOSURE,
                onTapConnect = onOpenSettings,
                onTapExposure = { toggleSheet(ActiveDockSheet.EXPOSURE) },
            )
        }

        if (isLandscape) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (!cleanMode && settings.railSide == RailSide.LEFT) {
                    LandscapeControlRail(
                        state = cameraState,
                        settings = settings,
                        isVideoPrimary = isVideoPrimary,
                        canRefocus = canRefocus,
                        photoCount = photoCount,
                        exposureOpen = activeSheet == ActiveDockSheet.EXPOSURE,
                        cameraOptionsOpen = activeSheet == ActiveDockSheet.CAMERA_OPTIONS,
                        loupeOpen = activeSheet == ActiveDockSheet.LOUPE,
                        overlaysOpen = activeSheet == ActiveDockSheet.OVERLAYS,
                        onToggleRec = onToggleRec,
                        onTakePhoto = onTakePhoto,
                        onTriggerRefocus = onTriggerRefocus,
                        onToggleExposure = { toggleSheet(ActiveDockSheet.EXPOSURE) },
                        onToggleCameraOptions = { toggleSheet(ActiveDockSheet.CAMERA_OPTIONS) },
                        onTogglePeaking = onTogglePeaking,
                        onToggleZebra = onToggleZebra,
                        onToggleHistogram = onToggleHistogram,
                        onToggleLoupePanel = { toggleSheet(ActiveDockSheet.LOUPE) },
                        onToggleMirror = onToggleMirror,
                        onTapGrid = onToggleGridQuick,
                        onLongPressGrid = { setSheet(ActiveDockSheet.OVERLAYS) },
                        onOpenGallery = onOpenGallery,
                        onEnterCleanMode = {
                            setSheet(ActiveDockSheet.NONE)
                            onSetCleanMode(true)
                        },
                        onOpenSettings = onOpenSettings,
                    )
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    LiveViewStage(
                        frame = currentFrame,
                        cameraState = cameraState,
                        settings = settings,
                        isVideoPrimary = isVideoPrimary,
                        canRefocus = canRefocus,
                        cleanMode = cleanMode,
                        isLandscape = true,
                        overlayDragActive = overlayDragActive,
                        shutterFlashTick = shutterFlashTick,
                        onTouchAf = onTouchAf,
                        onTriggerRefocus = onTriggerRefocus,
                        onUpdateOverlays = onUpdateOverlays,
                        onPrimaryTrigger = { if (isVideoPrimary) onToggleRec() else onTakePhoto() },
                        onExitCleanMode = { onSetCleanMode(false) },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    DockSubPanels(
                        visible = !cleanMode,
                        activeSheet = activeSheet,
                        cameraState = cameraState,
                        settings = settings,
                        selectedParam = selectedParam,
                        onSelectParam = { selectedParam = it },
                        onSelectExposureValue = onSelectExposureValue,
                        onSelectFocusMode = onSelectFocusMode,
                        onSelectWhiteBalance = onSelectWhiteBalance,
                        onSelectDriveMode = onSelectDriveMode,
                        onSelectSelfTimer = onSelectSelfTimer,
                        onSelectMeteringMode = onSelectMeteringMode,
                        onToggleFocusFrames = onToggleFocusFrames,
                        onToggleProxyVideo = onToggleProxyVideo,
                        onSetLoupeZoom = onSetLoupeZoom,
                        onUpdateOverlays = onUpdateOverlays,
                        onCloseSheet = { setSheet(ActiveDockSheet.NONE) },
                    )
                }

                if (!cleanMode && settings.railSide == RailSide.RIGHT) {
                    LandscapeControlRail(
                        state = cameraState,
                        settings = settings,
                        isVideoPrimary = isVideoPrimary,
                        canRefocus = canRefocus,
                        photoCount = photoCount,
                        exposureOpen = activeSheet == ActiveDockSheet.EXPOSURE,
                        cameraOptionsOpen = activeSheet == ActiveDockSheet.CAMERA_OPTIONS,
                        loupeOpen = activeSheet == ActiveDockSheet.LOUPE,
                        overlaysOpen = activeSheet == ActiveDockSheet.OVERLAYS,
                        onToggleRec = onToggleRec,
                        onTakePhoto = onTakePhoto,
                        onTriggerRefocus = onTriggerRefocus,
                        onToggleExposure = { toggleSheet(ActiveDockSheet.EXPOSURE) },
                        onToggleCameraOptions = { toggleSheet(ActiveDockSheet.CAMERA_OPTIONS) },
                        onTogglePeaking = onTogglePeaking,
                        onToggleZebra = onToggleZebra,
                        onToggleHistogram = onToggleHistogram,
                        onToggleLoupePanel = { toggleSheet(ActiveDockSheet.LOUPE) },
                        onToggleMirror = onToggleMirror,
                        onTapGrid = onToggleGridQuick,
                        onLongPressGrid = { setSheet(ActiveDockSheet.OVERLAYS) },
                        onOpenGallery = onOpenGallery,
                        onEnterCleanMode = {
                            setSheet(ActiveDockSheet.NONE)
                            onSetCleanMode(true)
                        },
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        } else {
            LiveViewStage(
                frame = currentFrame,
                cameraState = cameraState,
                settings = settings,
                isVideoPrimary = isVideoPrimary,
                canRefocus = canRefocus,
                cleanMode = cleanMode,
                isLandscape = false,
                overlayDragActive = overlayDragActive,
                shutterFlashTick = shutterFlashTick,
                onTouchAf = onTouchAf,
                onTriggerRefocus = onTriggerRefocus,
                onUpdateOverlays = onUpdateOverlays,
                onPrimaryTrigger = { if (isVideoPrimary) onToggleRec() else onTakePhoto() },
                onExitCleanMode = { onSetCleanMode(false) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            DockSubPanels(
                visible = !cleanMode,
                activeSheet = activeSheet,
                cameraState = cameraState,
                settings = settings,
                selectedParam = selectedParam,
                onSelectParam = { selectedParam = it },
                onSelectExposureValue = onSelectExposureValue,
                onSelectFocusMode = onSelectFocusMode,
                onSelectWhiteBalance = onSelectWhiteBalance,
                onSelectDriveMode = onSelectDriveMode,
                onSelectSelfTimer = onSelectSelfTimer,
                onSelectMeteringMode = onSelectMeteringMode,
                onToggleFocusFrames = onToggleFocusFrames,
                onToggleProxyVideo = onToggleProxyVideo,
                onSetLoupeZoom = onSetLoupeZoom,
                onUpdateOverlays = onUpdateOverlays,
                onCloseSheet = { setSheet(ActiveDockSheet.NONE) },
            )

            AnimatedVisibility(
                visible = !cleanMode,
                enter = slideInVertically { it } + fadeIn(tween(180)),
                exit = slideOutVertically { it } + fadeOut(tween(150)),
            ) {
                PortraitBottomDock(
                    state = cameraState,
                    settings = settings,
                    isVideoPrimary = isVideoPrimary,
                    canRefocus = canRefocus,
                    photoCount = photoCount,
                    exposureOpen = activeSheet == ActiveDockSheet.EXPOSURE,
                    cameraOptionsOpen = activeSheet == ActiveDockSheet.CAMERA_OPTIONS,
                    loupeOpen = activeSheet == ActiveDockSheet.LOUPE,
                    overlaysOpen = activeSheet == ActiveDockSheet.OVERLAYS,
                    onToggleRec = onToggleRec,
                    onTakePhoto = onTakePhoto,
                    onTriggerRefocus = onTriggerRefocus,
                    onToggleExposure = { toggleSheet(ActiveDockSheet.EXPOSURE) },
                    onToggleCameraOptions = { toggleSheet(ActiveDockSheet.CAMERA_OPTIONS) },
                    onTogglePeaking = onTogglePeaking,
                    onToggleZebra = onToggleZebra,
                    onToggleHistogram = onToggleHistogram,
                    onToggleLoupePanel = { toggleSheet(ActiveDockSheet.LOUPE) },
                    onToggleMirror = onToggleMirror,
                    onTapGrid = onToggleGridQuick,
                    onLongPressGrid = { setSheet(ActiveDockSheet.OVERLAYS) },
                    onOpenGallery = onOpenGallery,
                    onEnterCleanMode = {
                        setSheet(ActiveDockSheet.NONE)
                        onSetCleanMode(true)
                    },
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun DockSubPanels(
    visible: Boolean,
    activeSheet: ActiveDockSheet,
    cameraState: CameraState,
    settings: UserSettings,
    selectedParam: ExposureParam,
    onSelectParam: (ExposureParam) -> Unit,
    onSelectExposureValue: (ExposureParam, String) -> Unit,
    onSelectFocusMode: (FocusMode) -> Unit,
    onSelectWhiteBalance: (String) -> Unit,
    onSelectDriveMode: (String) -> Unit,
    onSelectSelfTimer: (Int) -> Unit,
    onSelectMeteringMode: (MeteringMode) -> Unit,
    onToggleFocusFrames: () -> Unit,
    onToggleProxyVideo: () -> Unit,
    onSetLoupeZoom: (Float) -> Unit,
    onUpdateOverlays: (OverlaySettings) -> Unit,
    onCloseSheet: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible && activeSheet == ActiveDockSheet.EXPOSURE,
        enter = slideInVertically { it / 2 } + fadeIn(tween(160)),
        exit = slideOutVertically { it / 2 } + fadeOut(tween(130)),
    ) {
        ImagingEdgeExposurePanel(
            state = cameraState,
            selectedParam = selectedParam,
            onSelectParam = onSelectParam,
            onSelectValue = onSelectExposureValue,
            onClose = onCloseSheet,
        )
    }

    AnimatedVisibility(
        visible = visible && activeSheet == ActiveDockSheet.CAMERA_OPTIONS,
        enter = slideInVertically { it / 2 } + fadeIn(tween(165)),
        exit = slideOutVertically { it / 2 } + fadeOut(tween(130)),
    ) {
        CameraOptionsPanel(
            state = cameraState,
            settings = settings,
            onSelectFocusMode = onSelectFocusMode,
            onSelectMeteringMode = onSelectMeteringMode,
            onSelectWhiteBalance = onSelectWhiteBalance,
            onSelectDriveMode = onSelectDriveMode,
            onSelectSelfTimer = onSelectSelfTimer,
            onToggleFocusFrames = onToggleFocusFrames,
            onToggleProxyVideo = onToggleProxyVideo,
            onClose = onCloseSheet,
        )
    }

    AnimatedVisibility(
        visible = visible && activeSheet == ActiveDockSheet.LOUPE,
        enter = slideInVertically { it / 2 } + fadeIn(tween(170)),
        exit = slideOutVertically { it / 2 } + fadeOut(tween(130)),
    ) {
        LoupeZoomPanel(
            zoom = if (settings.loupeEnabled) settings.loupeZoom else 1.0f,
            onChangeZoom = onSetLoupeZoom,
            onClose = onCloseSheet,
        )
    }

    AnimatedVisibility(
        visible = visible && activeSheet == ActiveDockSheet.OVERLAYS,
        enter = slideInVertically { it / 2 } + fadeIn(tween(170)),
        exit = slideOutVertically { it / 2 } + fadeOut(tween(130)),
    ) {
        OverlayPickerPanel(
            overlays = settings.overlays,
            onUpdate = onUpdateOverlays,
            onClose = onCloseSheet,
        )
    }
}

/**
 * Sehr dezenter WLAN-Signalstärke- & Latenz-Indikator für die obere Statusleiste.
 */
@Composable
private fun SubtleWifiSignalLatency(
    connected: Boolean,
    transportKind: ActiveTransportKind,
    signalBars: Int,
    latencyMs: Int?,
    fps: Int,
    showFps: Boolean,
    onClick: () -> Unit,
) {
    val barActiveColor = when {
        !connected -> SignalRecRed.copy(alpha = 0.65f)
        signalBars >= 3 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
        signalBars == 2 -> Color(0xFFC4861C)
        else -> SignalRecRed.copy(alpha = 0.78f)
    }
    val barInactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.20f)
    val mutedText = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // 4 dezente Mini-Signalbalken
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(1.6.dp),
            modifier = Modifier.height(11.dp),
        ) {
            val heights = listOf(3.5.dp, 5.8.dp, 8.2.dp, 10.6.dp)
            heights.forEachIndexed { idx, h ->
                val active = connected && signalBars > idx
                Box(
                    modifier = Modifier
                        .width(2.2.dp)
                        .height(h)
                        .clip(RoundedCornerShape(1.dp))
                        .background(if (active) barActiveColor else barInactiveColor)
                )
            }
        }

        val mediumTag = when (transportKind) {
            ActiveTransportKind.USB -> "USB"
            ActiveTransportKind.WIFI -> "WLAN"
            ActiveTransportKind.DEMO -> "Demo"
            ActiveTransportKind.DISCONNECTED -> "Getrennt"
        }
        val latencyLabel = when {
            !connected -> "Getrennt"
            transportKind == ActiveTransportKind.DEMO -> "Demo"
            latencyMs != null -> "$mediumTag · ${latencyMs}ms"
            else -> mediumTag
        }
        Text(
            text = if (showFps && connected && fps > 0) "$latencyLabel · ${fps}fps" else latencyLabel,
            style = TelemetryTextStyle,
            fontSize = 10.sp,
            color = mutedText,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun TopTelemetryBar(
    state: CameraState,
    effectiveShootMode: ShootMode,
    shootModeOverridden: Boolean,
    isPortrait: Boolean,
    exposureOpen: Boolean,
    onTapConnect: () -> Unit,
    onTapExposure: () -> Unit,
) {
    val isVideo = effectiveShootMode == ShootMode.MOVIE || state.isRecording || state.recordingState != RecordingState.IDLE
    val modeBadgeText = when {
        shootModeOverridden && effectiveShootMode == ShootMode.MOVIE -> "Video"
        shootModeOverridden && effectiveShootMode == ShootMode.STILL ->
            if (state.cameraModeLabel.equals("MOVIE", ignoreCase = true) || state.cameraModeLabel.equals("VIDEO", ignoreCase = true)) "Foto" else state.cameraModeLabel
        else -> state.cameraModeLabel
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Oben links: Erkannter oder manuell gewählter Kameramodus (antippbar für Settings)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (state.isRecording) SignalRecRed else MaterialTheme.colorScheme.surface
                        )
                        .border(
                            1.dp,
                            if (state.isRecording) SignalRecRed else MaterialTheme.colorScheme.outline,
                            RoundedCornerShape(9.dp),
                        )
                        .clickable(onClick = onTapConnect)
                        .padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (isVideo) Icons.Rounded.Videocam else Icons.Rounded.CameraAlt,
                        contentDescription = if (isVideo) "Videomodus" else "Fotomodus",
                        tint = if (state.isRecording) Color.White else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = modeBadgeText,
                        style = TelemetryTextStyle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (state.isRecording) Color.White else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                // Sehr dezenter WLAN-Signal- & Latenz-Indikator
                SubtleWifiSignalLatency(
                    connected = state.connected,
                    transportKind = state.activeTransport,
                    signalBars = state.wifiSignalBars,
                    latencyMs = state.latencyMs,
                    fps = state.fps,
                    showFps = !isPortrait,
                    onClick = onTapConnect,
                )

                Spacer(Modifier.weight(1f))

                // Belichtungswerte (antippbar für Drehregler)
                val expBg by animateColorAsState(
                    if (exposureOpen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    tween(140),
                    label = "expPillBg",
                )
                val expBorder by animateColorAsState(
                    if (exposureOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    tween(140),
                    label = "expPillBorder",
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(expBg)
                        .border(1.dp, expBorder, RoundedCornerShape(9.dp))
                        .clickable(onClick = onTapExposure)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(state.shutterSpeed, style = TelemetryTextStyle, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    Text("F${state.fNumber}", style = TelemetryTextStyle, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    Text("ISO ${state.iso}", style = TelemetryTextStyle, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    if (!isPortrait) {
                        Text(
                            "${state.ev} EV",
                            style = TelemetryTextStyle,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                if (state.recordingState != RecordingState.IDLE) {
                    val hrs = state.recSeconds / 3600
                    val mins = (state.recSeconds % 3600) / 60
                    val secs = state.recSeconds % 60
                    val timer = "%02d:%02d:%02d".format(hrs, mins, secs)
                    val recBg = when (state.recordingState) {
                        RecordingState.RECORDING -> SignalRecRed
                        RecordingState.STARTING -> Color(0xFFD97706)
                        RecordingState.STOPPING -> Color(0xFF475569)
                        RecordingState.IDLE -> SignalRecRed
                    }
                    val recText = when (state.recordingState) {
                        RecordingState.RECORDING -> "● $timer"
                        RecordingState.STARTING -> "Starte…"
                        RecordingState.STOPPING -> "Stoppe…"
                        RecordingState.IDLE -> timer
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(recBg)
                            .padding(horizontal = 7.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = recText,
                            style = TelemetryTextStyle,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
            )
        }
    }
}

@Composable
private fun LiveViewStage(
    frame: LiveViewFrame?,
    cameraState: CameraState,
    settings: UserSettings,
    isVideoPrimary: Boolean,
    canRefocus: Boolean,
    cleanMode: Boolean,
    isLandscape: Boolean,
    overlayDragActive: Boolean,
    shutterFlashTick: Int,
    onTouchAf: (Float, Float) -> Unit,
    onTriggerRefocus: () -> Unit,
    onUpdateOverlays: (OverlaySettings) -> Unit,
    onPrimaryTrigger: () -> Unit,
    onExitCleanMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    var visibleAfTimestamp by remember { mutableStateOf(0L) }
    val afPoint = cameraState.touchAf

    // Kurzes Auslöse-Aufblitzen beim Fotografieren
    val flashAlpha = remember { Animatable(0f) }
    LaunchedEffect(shutterFlashTick) {
        if (shutterFlashTick > 0) {
            flashAlpha.snapTo(0.45f)
            flashAlpha.animateTo(0f, tween(160))
        }
    }

    LaunchedEffect(afPoint?.timestampMs) {
        if (afPoint != null) {
            visibleAfTimestamp = afPoint.timestampMs
            delay(2200L)
            if (visibleAfTimestamp == afPoint.timestampMs) {
                visibleAfTimestamp = 0L
            }
        }
    }

    val targetZoom = if (settings.loupeEnabled) settings.loupeZoom.coerceIn(1.0f, 4.0f) else 1.0f
    val loupeScale by animateFloatAsState(
        targetValue = targetZoom,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f),
        label = "loupeScale",
    )

    // Echtzeit-Histogramm alle 4 Frames aus aktuellem LiveView-Frame berechnen
    val histogramMetrics = remember(frame?.sequence?.div(4), settings.histogramEnabled) {
        if (settings.histogramEnabled && frame != null) {
            MonitorAgslShaders.computeLiveHistogram(frame.bitmap)
        } else {
            null
        }
    }

    val latestFrame by rememberUpdatedState(frame)
    val latestOverlays by rememberUpdatedState(settings.overlays)
    val latestMirror by rememberUpdatedState(settings.mirrorEnabled)
    val latestOnTouchAf by rememberUpdatedState(onTouchAf)
    val latestOnUpdateOverlays by rememberUpdatedState(onUpdateOverlays)

    Box(
        modifier = modifier
            .background(Color(0xFF0A0D0C))
            .onSizeChanged { stageSize = it }
            .pointerInput(overlayDragActive, stageSize) {
                detectTapGestures { offset ->
                    val activeFrame = latestFrame
                    if (!overlayDragActive && activeFrame != null) {
                        val rect = MonitorAgslShaders.computeFitImageRect(
                            Size(stageSize.width.toFloat(), stageSize.height.toFloat()),
                            activeFrame.bitmap.width,
                            activeFrame.bitmap.height,
                        )
                        MonitorAgslShaders.tapToCameraNormalized(offset, rect, latestMirror)?.let { pt ->
                            latestOnTouchAf(pt.x, pt.y)
                        }
                    }
                }
            }
            .pointerInput(overlayDragActive, stageSize) {
                if (overlayDragActive) {
                    var currentOffX = 0f
                    var currentOffY = 0f
                    detectDragGestures(
                        onDragStart = {
                            currentOffX = latestOverlays.offsetX
                            currentOffY = latestOverlays.offsetY
                        },
                        onDrag = { change, dragAmount ->
                            val activeFrame = latestFrame ?: return@detectDragGestures
                            change.consume()
                            val rect = MonitorAgslShaders.computeFitImageRect(
                                Size(stageSize.width.toFloat(), stageSize.height.toFloat()),
                                activeFrame.bitmap.width,
                                activeFrame.bitmap.height,
                            )
                            if (rect.width > 1f && rect.height > 1f) {
                                currentOffX = (currentOffX + dragAmount.x / rect.width).coerceIn(-0.25f, 0.25f)
                                currentOffY = (currentOffY + dragAmount.y / rect.height).coerceIn(-0.25f, 0.25f)
                                latestOnUpdateOverlays(
                                    latestOverlays.copy(
                                        offsetX = currentOffX,
                                        offsetY = currentOffY,
                                    )
                                )
                            }
                        },
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (frame != null) {
            val effect = remember(
                frame.sequence,
                settings.peakingEnabled,
                settings.peakingColor,
                settings.peakingSensitivity,
                settings.zebraEnabled,
                settings.zebraLevel,
                settings.zebraShadowsEnabled,
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    MonitorAgslShaders.buildRenderEffectOrNull(
                        width = frame.bitmap.width.toFloat(),
                        height = frame.bitmap.height.toFloat(),
                        timeSec = (frame.timestampMs % 100000L) / 1000f,
                        peakingEnabled = settings.peakingEnabled,
                        peakingColor = settings.peakingColor,
                        peakingSensitivity = settings.peakingSensitivity,
                        zebraEnabled = settings.zebraEnabled,
                        zebraLevel = settings.zebraLevel,
                        zebraShadowsEnabled = settings.zebraShadowsEnabled,
                    )?.asComposeRenderEffect()
                } else {
                    null
                }
            }

            // Exakt auf den 3:2-Bildausschnitt begrenzen: Dual-Zebra (inkl. Schwarz-Zebra)
            // betrifft ausschließlich das Kamera-Livebild und niemals die Letterbox-Balken!
            val fitRect = MonitorAgslShaders.computeFitImageRect(
                Size(stageSize.width.toFloat(), stageSize.height.toFloat()),
                frame.bitmap.width,
                frame.bitmap.height,
            )

            if (fitRect.width > 0f && fitRect.height > 0f) {
                val fitWidthDp = with(density) { fitRect.width.toDp() }
                val fitHeightDp = with(density) { fitRect.height.toDp() }
                Box(
                    modifier = Modifier
                        .size(width = fitWidthDp, height = fitHeightDp)
                        .clipToBounds(),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = frame.bitmap.asImageBitmap(),
                        contentDescription = "Sony LiveView",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = (if (settings.mirrorEnabled) -1f else 1f) * loupeScale
                                scaleY = loupeScale
                                renderEffect = effect
                            },
                    )
                }
            } else {
                Image(
                    bitmap = frame.bitmap.asImageBitmap(),
                    contentDescription = "Sony LiveView",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Alle 6 Kompositions-Überlagerungen (transformierbar & exakt auf imageRect geclippt) + Touch-AF
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rect = MonitorAgslShaders.computeFitImageRect(size, frame.bitmap.width, frame.bitmap.height)
                if (rect.width > 0f && rect.height > 0f) {
                    val ov = settings.overlays

                    clipRect(
                        left = rect.left,
                        top = rect.top,
                        right = rect.right,
                        bottom = rect.bottom,
                    ) {
                        val lineCol = Color.White.copy(alpha = 0.46f)
                        val subtleCol = Color.White.copy(alpha = 0.28f)
                        val goldCol = Color(0xFFFFD87A).copy(alpha = 0.52f)
                        val stroke = 1.4f

                        fun mapPt(u: Float, v: Float): Offset = mapOverlayPoint(u, v, rect, ov)

                        fun drawPoly(points: List<Offset>, fill: Color? = null, strokeCol: Color? = null, strokeW: Float = 1.5f) {
                            if (points.size < 3) return
                            val path = Path().apply {
                                moveTo(points[0].x, points[0].y)
                                for (i in 1 until points.size) {
                                    lineTo(points[i].x, points[i].y)
                                }
                                close()
                            }
                            if (fill != null) drawPath(path, color = fill)
                            if (strokeCol != null) drawPath(path, color = strokeCol, style = Stroke(width = strokeW))
                        }

                        if (ov.ruleOfThirds) {
                            for (i in 1..2) {
                                val t = i / 3f
                                drawLine(lineCol, mapPt(t, -0.5f), mapPt(t, 1.5f), stroke)
                                drawLine(lineCol, mapPt(-0.5f, t), mapPt(1.5f, t), stroke)
                            }
                        }

                        if (ov.goldenRatio) {
                            for (f in listOf(0.382f, 0.618f)) {
                                drawLine(goldCol, mapPt(f, -0.5f), mapPt(f, 1.5f), stroke)
                                drawLine(goldCol, mapPt(-0.5f, f), mapPt(1.5f, f), stroke)
                            }
                        }

                        if (ov.goldenSpiral) {
                            drawGoldenSpiralOverlay(rect = rect, ov = ov)
                        }

                        if (ov.reels916) {
                            val halfW = (((rect.height * (9f / 16f)) / rect.width).coerceAtMost(1f)) / 2f
                            val l = 0.5f - halfW
                            val r = 0.5f + halfW
                            val dim = Color.Black.copy(alpha = 0.38f)
                            drawPoly(listOf(mapPt(-1f, -1f), mapPt(l, -1f), mapPt(l, 2f), mapPt(-1f, 2f)), fill = dim)
                            drawPoly(listOf(mapPt(r, -1f), mapPt(2f, -1f), mapPt(2f, 2f), mapPt(r, 2f)), fill = dim)
                            drawPoly(
                                listOf(mapPt(l, 0f), mapPt(r, 0f), mapPt(r, 1f), mapPt(l, 1f)),
                                strokeCol = Color.White.copy(alpha = 0.72f),
                                strokeW = 1.8f,
                            )
                        }

                        if (ov.cinema239) {
                            val halfH = (((rect.width / 2.39f) / rect.height).coerceAtMost(1f)) / 2f
                            val t = 0.5f - halfH
                            val b = 0.5f + halfH
                            val dim = Color.Black.copy(alpha = 0.48f)
                            drawPoly(listOf(mapPt(-1f, -1f), mapPt(2f, -1f), mapPt(2f, t), mapPt(-1f, t)), fill = dim)
                            drawPoly(listOf(mapPt(-1f, b), mapPt(2f, b), mapPt(2f, 2f), mapPt(-1f, 2f)), fill = dim)
                            drawLine(Color.White.copy(alpha = 0.62f), mapPt(-0.5f, t), mapPt(1.5f, t), 1.4f)
                            drawLine(Color.White.copy(alpha = 0.62f), mapPt(-0.5f, b), mapPt(1.5f, b), 1.4f)
                        }

                        if (ov.centerSafe90) {
                            drawPoly(
                                listOf(mapPt(0.05f, 0.05f), mapPt(0.95f, 0.05f), mapPt(0.95f, 0.95f), mapPt(0.05f, 0.95f)),
                                strokeCol = subtleCol,
                                strokeW = 1.4f,
                            )
                            val crossX = 8.dp.toPx() / rect.width
                            val crossY = 8.dp.toPx() / rect.height
                            drawLine(lineCol, mapPt(0.5f - crossX, 0.5f), mapPt(0.5f + crossX, 0.5f), 1.4f)
                            drawLine(lineCol, mapPt(0.5f, 0.5f - crossY), mapPt(0.5f, 0.5f + crossY), 1.4f)
                        }
                    }

                    // Live-Fokusrahmen direkt von der Sony ILCE-6600 (Payload 0x02 / Gesicht / Tracking / AF-Feld)
                    if (settings.showCameraFocusFrames && cameraState.cameraFocusFrames.isNotEmpty()) {
                        clipRect(
                            left = rect.left,
                            top = rect.top,
                            right = rect.right,
                            bottom = rect.bottom,
                        ) {
                            cameraState.cameraFocusFrames.forEach { ff ->
                                val rawL = ff.left.coerceIn(0f, 1f)
                                val rawR = ff.right.coerceIn(0f, 1f)
                                val nl = if (settings.mirrorEnabled) 1f - rawR else rawL
                                val nr = if (settings.mirrorEnabled) 1f - rawL else rawR
                                val nt = ff.top.coerceIn(0f, 1f)
                                val nb = ff.bottom.coerceIn(0f, 1f)

                                val fl = rect.left + rect.width * nl
                                val ft = rect.top + rect.height * nt
                                val fw = (rect.width * (nr - nl)).coerceAtLeast(14.dp.toPx())
                                val fh = (rect.height * (nb - nt)).coerceAtLeast(14.dp.toPx())

                                val frameColor = when {
                                    cameraState.focusStatus == FocusLockStatus.FAILED -> Color(0xFFF87171)
                                    ff.status == FocusFrameState.FOCUSED || cameraState.focusStatus == FocusLockStatus.FOCUSED -> Color(0xFF4ADE80)
                                    cameraState.focusStatus == FocusLockStatus.FOCUSING || ff.status == FocusFrameState.SELECTED -> Color(0xFFFBBF24)
                                    ff.category == FocusFrameCategory.FACE -> Color(0xFFE2E8F0)
                                    ff.status == FocusFrameState.MAIN -> Color.White.copy(alpha = 0.92f)
                                    else -> Color.White.copy(alpha = 0.62f)
                                }
                                val strokePx = if (ff.status == FocusFrameState.FOCUSED || ff.status == FocusFrameState.MAIN) 2.2.dp.toPx() else 1.5.dp.toPx()

                                if (ff.category == FocusFrameCategory.FACE) {
                                    drawRoundRect(
                                        color = frameColor,
                                        topLeft = Offset(fl, ft),
                                        size = Size(fw, fh),
                                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                                        style = Stroke(width = strokePx),
                                    )
                                } else {
                                    val arm = (minOf(fw, fh) * 0.28f).coerceIn(6.dp.toPx(), 16.dp.toPx())
                                    val fr = fl + fw
                                    val fb = ft + fh
                                    drawLine(frameColor, Offset(fl, ft), Offset(fl + arm, ft), strokePx, StrokeCap.Round)
                                    drawLine(frameColor, Offset(fl, ft), Offset(fl, ft + arm), strokePx, StrokeCap.Round)
                                    drawLine(frameColor, Offset(fr, ft), Offset(fr - arm, ft), strokePx, StrokeCap.Round)
                                    drawLine(frameColor, Offset(fr, ft), Offset(fr, ft + arm), strokePx, StrokeCap.Round)
                                    drawLine(frameColor, Offset(fl, fb), Offset(fl + arm, fb), strokePx, StrokeCap.Round)
                                    drawLine(frameColor, Offset(fl, fb), Offset(fl, fb - arm), strokePx, StrokeCap.Round)
                                    drawLine(frameColor, Offset(fr, fb), Offset(fr - arm, fb), strokePx, StrokeCap.Round)
                                    drawLine(frameColor, Offset(fr, fb), Offset(fr, fb - arm), strokePx, StrokeCap.Round)
                                }
                            }
                        }
                    }

                    // Touch-AF Fokusrahmen (immer unverzerrt auf Sensor-Koordinaten)
                    if (afPoint != null && afPoint.timestampMs == visibleAfTimestamp) {
                        val nx = if (settings.mirrorEnabled) 1f - afPoint.x else afPoint.x
                        val cx = rect.left + rect.width * nx
                        val cy = rect.top + rect.height * afPoint.y
                        val half = 26.dp.toPx()
                        val arm = 10.dp.toPx()
                        val afCol = when (cameraState.focusStatus) {
                            FocusLockStatus.FOCUSING -> Color(0xFFFBBF24)
                            FocusLockStatus.FAILED -> Color(0xFFF87171)
                            else -> Color(0xFF4ADE80)
                        }
                        val sw = 2.4.dp.toPx()

                        drawLine(afCol, Offset(cx - half, cy - half), Offset(cx - half + arm, cy - half), sw, StrokeCap.Round)
                        drawLine(afCol, Offset(cx - half, cy - half), Offset(cx - half, cy - half + arm), sw, StrokeCap.Round)
                        drawLine(afCol, Offset(cx + half, cy - half), Offset(cx + half - arm, cy - half), sw, StrokeCap.Round)
                        drawLine(afCol, Offset(cx + half, cy - half), Offset(cx + half, cy - half + arm), sw, StrokeCap.Round)
                        drawLine(afCol, Offset(cx - half, cy + half), Offset(cx - half + arm, cy + half), sw, StrokeCap.Round)
                        drawLine(afCol, Offset(cx - half, cy + half), Offset(cx - half, cy + half - arm), sw, StrokeCap.Round)
                        drawLine(afCol, Offset(cx + half, cy + half), Offset(cx + half - arm, cy + half), sw, StrokeCap.Round)
                        drawLine(afCol, Offset(cx + half, cy + half), Offset(cx + half, cy + half - arm), sw, StrokeCap.Round)
                        drawCircle(afCol, radius = 2.5.dp.toPx(), center = Offset(cx, cy))
                    }
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = cameraState.statusText,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                )
                Text(
                    text = "Tippe oben auf Signal oder unten auf Setup",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                )
            }
        }

        // Unverwechselbarer Tally-Rahmen + bestätigtes REC-Badge (erst bei echter Kamera-Bestätigung!)
        if (cameraState.recordingState != RecordingState.IDLE) {
            val recPulseTransition = rememberInfiniteTransition(label = "recTallyPulse")
            val pulseAlpha by recPulseTransition.animateFloat(
                initialValue = 0.45f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(tween(620), RepeatMode.Reverse),
                label = "recPulseAlpha",
            )
            if (cameraState.recordingState == RecordingState.RECORDING) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(3.dp, SignalRecRed.copy(alpha = 0.55f + 0.4f * pulseAlpha))
                )
            }
            val hrs = cameraState.recSeconds / 3600
            val mins = (cameraState.recSeconds % 3600) / 60
            val secs = cameraState.recSeconds % 60
            val timerStr = "%02d:%02d:%02d".format(hrs, mins, secs)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when (cameraState.recordingState) {
                            RecordingState.RECORDING -> SignalRecRed.copy(alpha = 0.92f)
                            RecordingState.STARTING -> Color(0xE6D97706)
                            RecordingState.STOPPING -> Color(0xCC334155)
                            RecordingState.IDLE -> Color.Transparent
                        }
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = pulseAlpha))
                )
                Text(
                    text = when (cameraState.recordingState) {
                        RecordingState.RECORDING -> "REC $timerStr"
                        RecordingState.STARTING -> "Starte REC…"
                        RecordingState.STOPPING -> "Stoppe Aufnahme…"
                        RecordingState.IDLE -> ""
                    },
                    style = TelemetryTextStyle,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Sofortiges Auslöser-Feedback (sanftes weißes Aufblitzen)
        if (flashAlpha.value > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = flashAlpha.value))
            )
        }

        // Dezente aktive Helfer-Badges oben links
        if (!cleanMode && (settings.peakingEnabled || settings.zebraEnabled || settings.loupeEnabled)) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (settings.peakingEnabled) {
                    LiveViewOverlayTag(
                        text = "Schärfe",
                        accentDot = Color(settings.peakingColor.argb),
                    )
                }
                if (settings.zebraEnabled) {
                    LiveViewOverlayTag(
                        text = if (settings.zebraShadowsEnabled) "Zebra ±${settings.zebraLevel.percent}%" else "Zebra ${settings.zebraLevel.percent}%",
                        accentDot = Color.White,
                    )
                }
                if (settings.loupeEnabled) {
                    LiveViewOverlayTag(
                        text = "${"%.1f".format(settings.loupeZoom)}×",
                        accentDot = Color(0xFF8BE2A8),
                    )
                }
            }
        }

        // Einblendbares Echtzeit-Histogramm + Live-Belichtungsbalance (unten links: kollidiert nie mit Bannern oben!)
        AnimatedVisibility(
            visible = histogramMetrics != null,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp),
        ) {
            histogramMetrics?.let { metrics ->
                LiveHistogramHud(
                    metrics = metrics,
                    cameraEv = cameraState.ev,
                )
            }
        }

        // Clean Mode: Schwebender Auslöser + EIN einziger kompakter Einblenden-Button (kein langer Text!)
        if (cleanMode) {
            var pressed by remember { mutableStateOf(false) }
            val btnScale by animateFloatAsState(
                targetValue = if (pressed) 0.90f else 1f,
                animationSpec = spring(dampingRatio = 0.65f, stiffness = 580f),
                label = "cleanShutterScale",
            )
            LaunchedEffect(pressed) {
                if (pressed) {
                    delay(120L)
                    pressed = false
                }
            }

            // Auslöser + Refokus bleiben im Clean Mode voll nutzbar!
            Row(
                modifier = Modifier
                    .align(if (isLandscape) Alignment.CenterEnd else Alignment.BottomCenter)
                    .padding(if (isLandscape) 18.dp else 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Kompakter Refokus-Button (nur anzeigen, wenn AF über Kamera/WLAN unterstützt wird)
                if (canRefocus) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.50f))
                            .border(
                                width = 1.5.dp,
                                color = when (cameraState.focusStatus) {
                                    FocusLockStatus.FOCUSED -> Color(0xFF4ADE80)
                                    FocusLockStatus.FOCUSING -> Color(0xFFFBBF24)
                                    FocusLockStatus.FAILED -> Color(0xFFF87171)
                                    FocusLockStatus.IDLE -> Color.White.copy(alpha = 0.55f)
                                },
                                shape = CircleShape,
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTriggerRefocus()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "AF",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .scale(btnScale)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.34f))
                        .border(
                            width = 2.8.dp,
                            color = if (isVideoPrimary) SignalRecRed else Color.White.copy(alpha = 0.92f),
                            shape = CircleShape,
                        )
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                cameraState.recordingState == RecordingState.RECORDING -> SignalRecRed
                                isVideoPrimary -> SignalRecRed.copy(alpha = 0.92f)
                                else -> Color.White.copy(alpha = 0.92f)
                            }
                        )
                        .clickable {
                            pressed = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onPrimaryTrigger()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (cameraState.recordingState == RecordingState.STARTING || cameraState.recordingState == RecordingState.STOPPING) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.4.dp,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                cameraState.recordingState == RecordingState.RECORDING -> Icons.Rounded.Stop
                                isVideoPrimary -> Icons.Rounded.Videocam
                                else -> Icons.Rounded.CameraAlt
                            },
                            contentDescription = if (isVideoPrimary) "Videoaufnahme starten oder stoppen" else "Foto auslösen",
                            tint = if (isVideoPrimary) Color.White else Color(0xFF141816),
                            modifier = Modifier.size(23.dp),
                        )
                    }
                }
            }

            // Kompakter, dezenter UI-Einblenden-Button (nur Symbol, kein langer Text)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black.copy(alpha = 0.54f))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                    .clickable(onClick = onExitCleanMode),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Visibility,
                    contentDescription = "UI einblenden",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun LiveHistogramHud(
    metrics: LiveHistogramMetrics,
    cameraEv: String,
) {
    val ev = metrics.exposureBalanceEv
    val (statusText, statusColor) = when {
        ev > 0.75f -> "Überbelichtet" to Color(0xFFFF6B57)
        ev < -0.75f -> "Unterbelichtet" to Color(0xFF5FB3FF)
        metrics.highlightClipPct > 6.5f -> "Lichter clippen" to Color(0xFFF5B041)
        metrics.shadowClipPct > 8.5f -> "Schatten clippen" to Color(0xFF5FB3FF)
        else -> "Ausgewogen" to Color(0xFF8BE2A8)
    }
    val evFormatted = if (ev >= 0f) "+${"%.1f".format(ev)}" else "${"%.1f".format(ev)}"

    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Color(0xB80E1210))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(11.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // RGB + Luma Histogramm-Grafik
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
        ) {
            val w = size.width
            val h = size.height
            val n = metrics.bins.size
            if (n < 2) return@Canvas

            // Dezente Vertikal-Hilfslinien
            for (i in 1..3) {
                val gx = w * (i / 4f)
                drawLine(Color.White.copy(alpha = 0.12f), Offset(gx, 0f), Offset(gx, h), 1f)
            }

            fun drawChannel(bins: FloatArray, fill: Color, stroke: Color) {
                val path = Path().apply {
                    moveTo(0f, h)
                    for (i in bins.indices) {
                        val x = (i.toFloat() / (n - 1)) * w
                        val y = h - (bins[i].coerceIn(0f, 1f) * (h - 2f))
                        lineTo(x, y)
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(path, color = fill)
                drawPath(path, color = stroke, style = Stroke(width = 1.1f))
            }

            drawChannel(metrics.redBins, Color(0x40FF4D42), Color(0xAAFF5E54))
            drawChannel(metrics.greenBins, Color(0x3857E389), Color(0xAA6BF09A))
            drawChannel(metrics.blueBins, Color(0x404AA3FF), Color(0xAA5DB4FF))
            drawChannel(metrics.bins, Color(0x45FFFFFF), Color(0xDDF4F7F5))
        }

        // Live-Belichtungswaage (-2 .. 0 .. +2 EV)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
            ) {
                val midY = size.height / 2f
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.18f),
                    topLeft = Offset(0f, midY - 1.5f),
                    size = Size(size.width, 3f),
                    cornerRadius = CornerRadius(2f, 2f),
                )
                // 5 Markierungen (-2, -1, 0, +1, +2)
                for (i in 0..4) {
                    val tx = size.width * (i / 4f)
                    val tickH = if (i == 2) 8f else 5f
                    drawLine(
                        color = Color.White.copy(alpha = if (i == 2) 0.7f else 0.35f),
                        start = Offset(tx, midY - tickH / 2f),
                        end = Offset(tx, midY + tickH / 2f),
                        strokeWidth = if (i == 2) 1.6f else 1f,
                    )
                }
                val norm = ((ev + 2f) / 4f).coerceIn(0.03f, 0.97f)
                drawCircle(
                    color = statusColor,
                    radius = 4.2f,
                    center = Offset(size.width * norm, midY),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = statusText,
                    color = statusColor,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = "$evFormatted · EV $cameraEv",
                    style = TelemetryTextStyle,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 9.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun LiveViewOverlayTag(text: String, accentDot: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.60f))
            .padding(horizontal = 7.dp, vertical = 3.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(accentDot))
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/**
 * Icon-Only Werkzeug-Button (kein Text unterhalb der Symbole!) mit optionalem Long-Press & Zähler-Badge.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun IconOnlyTile(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    highlightColor: Color = MaterialTheme.colorScheme.primary,
    badgeCount: Int = 0,
    hasSubmenuDot: Boolean = false,
) {
    val haptic = LocalHapticFeedback.current
    val bg by animateColorAsState(
        if (active) highlightColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
        tween(150),
        label = "iconTileBg",
    )
    val border by animateColorAsState(
        if (active) highlightColor else MaterialTheme.colorScheme.outline,
        tween(150),
        label = "iconTileBorder",
    )
    val fg by animateColorAsState(
        if (active) highlightColor else MaterialTheme.colorScheme.onSurface,
        tween(150),
        label = "iconTileFg",
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .border(if (active) 1.4.dp else 1.dp, border, RoundedCornerShape(13.dp))
            .combinedClickable(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
                onLongClick = if (onLongClick != null) {
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    }
                } else null,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fg,
            modifier = Modifier.size(21.dp),
        )
        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (badgeCount > 99) "99" else badgeCount.toString(),
                    color = Color.White,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        } else if (hasSubmenuDot) {
            // Dezenter Eck-Hinweis für Long-Press-Auswahl (Raster)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .size(4.5.dp)
                    .clip(CircleShape)
                    .background(fg.copy(alpha = 0.55f))
            )
        }
    }
}

/**
 * Dedizierter Refokus-Button (simuliert halbes Antippen des Auslösers mit Live-Fokusstatus).
 */
@Composable
private fun AfRefocusTile(
    focusStatus: FocusLockStatus,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val accent by animateColorAsState(
        when (focusStatus) {
            FocusLockStatus.FOCUSED -> Color(0xFF16A34A)
            FocusLockStatus.FOCUSING -> Color(0xFFD97706)
            FocusLockStatus.FAILED -> SignalRecRed
            FocusLockStatus.IDLE -> MaterialTheme.colorScheme.onSurface
        },
        tween(150),
        label = "afAccent",
    )
    val active = focusStatus != FocusLockStatus.IDLE
    val bg by animateColorAsState(
        if (active) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
        tween(150),
        label = "afBg",
    )
    val border by animateColorAsState(
        if (active) accent else MaterialTheme.colorScheme.outline,
        tween(150),
        label = "afBorder",
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .border(if (active) 1.5.dp else 1.dp, border, RoundedCornerShape(13.dp))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.CenterFocusWeak,
            contentDescription = "Neu fokussieren (Auslöser antippen)",
            tint = accent,
            modifier = Modifier.size(21.dp),
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(5.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(
                    when (focusStatus) {
                        FocusLockStatus.FOCUSED -> Color(0xFF22C55E)
                        FocusLockStatus.FOCUSING -> Color(0xFFF59E0B)
                        FocusLockStatus.FAILED -> SignalRecRed
                        FocusLockStatus.IDLE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    }
                )
        )
    }
}

/**
 * Schlanke Icon-Only Seitenleiste für Querformat (mehr Platz für das Livebild!).
 */
@Composable
private fun LandscapeControlRail(
    state: CameraState,
    settings: UserSettings,
    isVideoPrimary: Boolean,
    canRefocus: Boolean,
    photoCount: Int,
    exposureOpen: Boolean,
    cameraOptionsOpen: Boolean,
    loupeOpen: Boolean,
    overlaysOpen: Boolean,
    onToggleRec: () -> Unit,
    onTakePhoto: () -> Unit,
    onTriggerRefocus: () -> Unit,
    onToggleExposure: () -> Unit,
    onToggleCameraOptions: () -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleLoupePanel: () -> Unit,
    onToggleMirror: () -> Unit,
    onTapGrid: () -> Unit,
    onLongPressGrid: () -> Unit,
    onOpenGallery: () -> Unit,
    onEnterCleanMode: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .width(104.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // Zentraler Auslöser / REC
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .border(2.8.dp, if (isVideoPrimary) SignalRecRed else MaterialTheme.colorScheme.primary, CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(if (isVideoPrimary) SignalRecRed else MaterialTheme.colorScheme.primary)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (isVideoPrimary) onToggleRec() else onTakePhoto()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (state.recordingState == RecordingState.STARTING ||
                state.recordingState == RecordingState.STOPPING ||
                (!isVideoPrimary && state.shutterBusy)
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.3.dp,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                Icon(
                    imageVector = when {
                        state.recordingState == RecordingState.RECORDING -> Icons.Rounded.Stop
                        isVideoPrimary -> Icons.Rounded.Videocam
                        else -> Icons.Rounded.CameraAlt
                    },
                    contentDescription = if (isVideoPrimary) "Videoaufnahme" else "Foto auslösen",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            if (canRefocus) {
                AfRefocusTile(
                    focusStatus = state.focusStatus,
                    onClick = onTriggerRefocus,
                    modifier = Modifier.weight(1f).height(38.dp),
                )
            }
            IconOnlyTile(
                icon = Icons.Rounded.Camera,
                contentDescription = "Kamera-Optionen",
                active = cameraOptionsOpen,
                onClick = onToggleCameraOptions,
                modifier = Modifier.weight(1f).height(38.dp),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            IconOnlyTile(Icons.Rounded.Tune, "Belichtung", exposureOpen, onToggleExposure, Modifier.weight(1f).height(38.dp))
            IconOnlyTile(Icons.Rounded.CenterFocusStrong, "Schärfe-Peaking", settings.peakingEnabled, onTogglePeaking, Modifier.weight(1f).height(38.dp), highlightColor = Color(0xFFD93025))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            IconOnlyTile(Icons.Rounded.WbSunny, "Zebra", settings.zebraEnabled, onToggleZebra, Modifier.weight(1f).height(38.dp))
            IconOnlyTile(Icons.Rounded.Equalizer, "Histogramm", settings.histogramEnabled, onToggleHistogram, Modifier.weight(1f).height(38.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            IconOnlyTile(Icons.Rounded.ZoomIn, "Lupe Zoom", settings.loupeEnabled || loupeOpen, onToggleLoupePanel, Modifier.weight(1f).height(38.dp))
            IconOnlyTile(Icons.Rounded.Flip, "Spiegeln", settings.mirrorEnabled, onToggleMirror, Modifier.weight(1f).height(38.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            IconOnlyTile(
                icon = Icons.Rounded.GridOn,
                contentDescription = "Raster und Überlagerungen (lange drücken für Auswahl)",
                active = settings.overlays.anyEnabled() || overlaysOpen,
                onClick = onTapGrid,
                onLongClick = onLongPressGrid,
                hasSubmenuDot = true,
                modifier = Modifier.weight(1f).height(38.dp),
            )
            IconOnlyTile(Icons.Rounded.PhotoLibrary, "Galerie", false, onOpenGallery, Modifier.weight(1f).height(38.dp), badgeCount = photoCount)
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            IconOnlyTile(Icons.Rounded.VisibilityOff, "UI ausblenden", false, onEnterCleanMode, Modifier.weight(1f).height(38.dp))
            IconOnlyTile(Icons.Rounded.Settings, "Einstellungen", false, onOpenSettings, Modifier.weight(1f).height(38.dp))
        }
    }
}

/**
 * Hochformat-Dock (Icon-Only ohne überflüssigen Text unter Symbolen).
 */
@Composable
private fun PortraitBottomDock(
    state: CameraState,
    settings: UserSettings,
    isVideoPrimary: Boolean,
    canRefocus: Boolean,
    photoCount: Int,
    exposureOpen: Boolean,
    cameraOptionsOpen: Boolean,
    loupeOpen: Boolean,
    overlaysOpen: Boolean,
    onToggleRec: () -> Unit,
    onTakePhoto: () -> Unit,
    onTriggerRefocus: () -> Unit,
    onToggleExposure: () -> Unit,
    onToggleCameraOptions: () -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleHistogram: () -> Unit,
    onToggleLoupePanel: () -> Unit,
    onToggleMirror: () -> Unit,
    onTapGrid: () -> Unit,
    onLongPressGrid: () -> Unit,
    onOpenGallery: () -> Unit,
    onEnterCleanMode: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var triggerPressed by remember { mutableStateOf(false) }
    val shutterScale by animateFloatAsState(
        targetValue = if (triggerPressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 600f),
        label = "shutterScale",
    )
    LaunchedEffect(triggerPressed) {
        if (triggerPressed) {
            delay(130L)
            triggerPressed = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Zeile 1: 6 reine Symbol-Tasten (Schärfe, Zebra, Histogramm, Lupe, Spiegel, Raster[Long-Press])
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconOnlyTile(
                    icon = Icons.Rounded.CenterFocusStrong,
                    contentDescription = "Schärfe-Peaking",
                    active = settings.peakingEnabled,
                    highlightColor = Color(0xFFD93025),
                    onClick = onTogglePeaking,
                    modifier = Modifier.weight(1f).height(44.dp),
                )
                IconOnlyTile(
                    icon = Icons.Rounded.WbSunny,
                    contentDescription = "Dual-Zebra (Hell & Dunkel)",
                    active = settings.zebraEnabled,
                    onClick = onToggleZebra,
                    modifier = Modifier.weight(1f).height(44.dp),
                )
                IconOnlyTile(
                    icon = Icons.Rounded.Equalizer,
                    contentDescription = "Live-Histogramm & Belichtungswaage",
                    active = settings.histogramEnabled,
                    onClick = onToggleHistogram,
                    modifier = Modifier.weight(1f).height(44.dp),
                )
                IconOnlyTile(
                    icon = Icons.Rounded.ZoomIn,
                    contentDescription = "Lupe Zoomregler öffnen",
                    active = settings.loupeEnabled || loupeOpen,
                    onClick = onToggleLoupePanel,
                    modifier = Modifier.weight(1f).height(44.dp),
                )
                IconOnlyTile(
                    icon = Icons.Rounded.Flip,
                    contentDescription = "Bild spiegeln",
                    active = settings.mirrorEnabled,
                    onClick = onToggleMirror,
                    modifier = Modifier.weight(1f).height(44.dp),
                )
                IconOnlyTile(
                    icon = Icons.Rounded.GridOn,
                    contentDescription = "Raster an/aus, lange drücken für Auswahl",
                    active = settings.overlays.anyEnabled() || overlaysOpen,
                    onClick = onTapGrid,
                    onLongClick = onLongPressGrid,
                    hasSubmenuDot = true,
                    modifier = Modifier.weight(1f).height(44.dp),
                )
            }

            // Zeile 2: Symmetrische Hauptleiste (Belichtung, Kamera-Optionen, AF | Auslöser | Galerie, UI aus, Setup)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconOnlyTile(
                    icon = Icons.Rounded.Tune,
                    contentDescription = "Belichtung",
                    active = exposureOpen,
                    onClick = onToggleExposure,
                    modifier = Modifier.weight(1f).height(48.dp),
                )
                IconOnlyTile(
                    icon = Icons.Rounded.Camera,
                    contentDescription = "Kamera-Optionen (Fokusmodus, Messung, WB, Antrieb)",
                    active = cameraOptionsOpen,
                    onClick = onToggleCameraOptions,
                    modifier = Modifier.weight(1f).height(48.dp),
                )
                if (canRefocus) {
                    AfRefocusTile(
                        focusStatus = state.focusStatus,
                        onClick = onTriggerRefocus,
                        modifier = Modifier.weight(1f).height(48.dp),
                    )
                }

                // Zentraler Auslöser (passt sich automatisch dem erkannten Foto/Video-Modus an)
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .scale(shutterScale)
                        .clip(CircleShape)
                        .border(
                            width = 3.dp,
                            color = if (isVideoPrimary) SignalRecRed else MaterialTheme.colorScheme.primary,
                            shape = CircleShape,
                        )
                        .padding(5.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                state.recordingState == RecordingState.RECORDING -> SignalRecRed
                                isVideoPrimary -> SignalRecRed.copy(alpha = 0.92f)
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                        .clickable {
                            triggerPressed = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (isVideoPrimary) onToggleRec() else onTakePhoto()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.recordingState == RecordingState.STARTING ||
                        state.recordingState == RecordingState.STOPPING ||
                        (!isVideoPrimary && state.shutterBusy)
                    ) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.4.dp,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                state.recordingState == RecordingState.RECORDING -> Icons.Rounded.Stop
                                isVideoPrimary -> Icons.Rounded.Videocam
                                else -> Icons.Rounded.CameraAlt
                            },
                            contentDescription = if (isVideoPrimary) "Videoaufnahme starten oder stoppen" else "Foto auslösen",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }

                IconOnlyTile(
                    icon = Icons.Rounded.PhotoLibrary,
                    contentDescription = "Galerie",
                    active = false,
                    badgeCount = photoCount,
                    onClick = onOpenGallery,
                    modifier = Modifier.weight(1f).height(48.dp),
                )
                IconOnlyTile(
                    icon = Icons.Rounded.VisibilityOff,
                    contentDescription = "UI ausblenden",
                    active = false,
                    onClick = onEnterCleanMode,
                    modifier = Modifier.weight(1f).height(48.dp),
                )
                IconOnlyTile(
                    icon = Icons.Rounded.Settings,
                    contentDescription = "Einstellungen",
                    active = false,
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f).height(48.dp),
                )
            }
        }
    }
}

/**
 * Animierter Lupen-Zoom-Regler (1.0× – 4.0×) mit Schnellstufen.
 */
@Composable
private fun LoupeZoomPanel(
    zoom: Float,
    onChangeZoom: (Float) -> Unit,
    onClose: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val presets = listOf(1.0f, 1.5f, 2.0f, 3.0f, 4.0f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Rounded.ZoomIn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "${"%.1f".format(zoom)}×",
                        style = TelemetryTextStyle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    presets.forEach { p ->
                        val active = abs(zoom - p) < 0.08f
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                                .border(
                                    1.dp,
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(9.dp),
                                )
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onChangeZoom(p)
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = if (p == p.roundToInt().toFloat()) "${p.roundToInt()}×" else "${"%.1f".format(p)}×",
                                style = TelemetryTextStyle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(9.dp))
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Lupe schließen", modifier = Modifier.size(16.dp))
                    }
                }
            }

            Slider(
                value = zoom.coerceIn(1.0f, 4.0f),
                onValueChange = { raw ->
                    val snapped = (raw * 10f).roundToInt() / 10f
                    if (abs(snapped - zoom) >= 0.09f) {
                        onChangeZoom(snapped)
                    }
                },
                valueRange = 1.0f..4.0f,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.outline,
                ),
                modifier = Modifier.fillMaxWidth().height(34.dp),
            )
        }
    }
}

/**
 * Transformiert normalisierte Raster-Koordinaten (0..1) mittels Spiegeln, 90°-Drehung und Versatz.
 */
private fun mapOverlayPoint(u: Float, v: Float, rect: Rect, ov: OverlaySettings): Offset {
    var cx = u - 0.5f
    var cy = v - 0.5f
    if (ov.flipH) cx = -cx
    if (ov.flipV) cy = -cy
    val rot = ((ov.rotationDeg % 360) + 360) % 360
    val rx: Float
    val ry: Float
    when (rot) {
        90 -> {
            rx = -cy
            ry = cx
        }
        180 -> {
            rx = -cx
            ry = -cy
        }
        270 -> {
            rx = cy
            ry = -cx
        }
        else -> {
            rx = cx
            ry = cy
        }
    }
    val tx = rx + 0.5f + ov.offsetX.coerceIn(-0.25f, 0.25f)
    val ty = ry + 0.5f + ov.offsetY.coerceIn(-0.25f, 0.25f)
    return Offset(rect.left + rect.width * tx, rect.top + rect.height * ty)
}

/**
 * Zeichnet eine kontinuierliche Goldene Spirale (8 Phi-Viertelbögen + 7 Unterteilungslinien)
 * exakt transformiert auf den LiveView-Bildausschnitt.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGoldenSpiralOverlay(
    rect: Rect,
    ov: OverlaySettings,
) {
    val invPhi = 0.6180339887f
    var x0 = 0f
    var y0 = 0f
    var x1 = 1f
    var y1 = 1f

    val spiralPath = Path()
    var hasStarted = false
    val dividerCol = Color(0xFFFFD87A).copy(alpha = 0.28f)
    val spiralCol = Color(0xFFFFD87A).copy(alpha = 0.84f)
    val stepsPerArc = 16

    for (step in 0 until 8) {
        val w = x1 - x0
        val h = y1 - y0
        val cx: Float
        val cy: Float
        val rx: Float
        val ry: Float
        val startRad: Float
        val endRad: Float

        when (step % 4) {
            0 -> {
                // Quadrat links abtrennen
                val splitX = x0 + w * invPhi
                drawLine(dividerCol, mapOverlayPoint(splitX, y0, rect, ov), mapOverlayPoint(splitX, y1, rect, ov), 1.1f)
                cx = splitX
                cy = y1
                rx = splitX - x0
                ry = h
                startRad = PI.toFloat()
                endRad = (1.5 * PI).toFloat()
                x0 = splitX
            }
            1 -> {
                // Quadrat oben abtrennen
                val splitY = y0 + h * invPhi
                drawLine(dividerCol, mapOverlayPoint(x0, splitY, rect, ov), mapOverlayPoint(x1, splitY, rect, ov), 1.1f)
                cx = x0
                cy = splitY
                rx = w
                ry = splitY - y0
                startRad = (1.5 * PI).toFloat()
                endRad = (2.0 * PI).toFloat()
                y0 = splitY
            }
            2 -> {
                // Quadrat rechts abtrennen
                val splitX = x1 - w * invPhi
                drawLine(dividerCol, mapOverlayPoint(splitX, y0, rect, ov), mapOverlayPoint(splitX, y1, rect, ov), 1.1f)
                cx = splitX
                cy = y0
                rx = x1 - splitX
                ry = h
                startRad = 0f
                endRad = (0.5 * PI).toFloat()
                x1 = splitX
            }
            else -> {
                // Quadrat unten abtrennen
                val splitY = y1 - h * invPhi
                drawLine(dividerCol, mapOverlayPoint(x0, splitY, rect, ov), mapOverlayPoint(x1, splitY, rect, ov), 1.1f)
                cx = x1
                cy = splitY
                rx = w
                ry = y1 - splitY
                startRad = (0.5 * PI).toFloat()
                endRad = PI.toFloat()
                y1 = splitY
            }
        }

        for (i in 0..stepsPerArc) {
            if (step > 0 && i == 0) continue
            val t = i.toFloat() / stepsPerArc
            val ang = startRad + (endRad - startRad) * t
            val u = cx + rx * cos(ang)
            val v = cy + ry * sin(ang)
            val pt = mapOverlayPoint(u, v, rect, ov)
            if (!hasStarted) {
                spiralPath.moveTo(pt.x, pt.y)
                hasStarted = true
            } else {
                spiralPath.lineTo(pt.x, pt.y)
            }
        }
    }

    drawPath(
        path = spiralPath,
        color = spiralCol,
        style = Stroke(width = 2.0f, cap = StrokeCap.Round),
    )
}

/**
 * Saubere Auswahlleiste für Raster, Goldene Spirale & Transformationen (Spiegeln, Drehen, Verschieben).
 */
@Composable
private fun OverlayPickerPanel(
    overlays: OverlaySettings,
    onUpdate: (OverlaySettings) -> Unit,
    onClose: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Raster & Überlagerungen",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (overlays.anyEnabled()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(9.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdate(overlays.clearOverlays())
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        ) {
                            Text("Alle aus", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(9.dp))
                            .clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Schließen", modifier = Modifier.size(16.dp))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                OverlayToggleChip("Drittel-Regel", overlays.ruleOfThirds) {
                    onUpdate(overlays.copy(ruleOfThirds = !overlays.ruleOfThirds))
                }
                OverlayToggleChip("Goldener Schnitt", overlays.goldenRatio) {
                    onUpdate(overlays.copy(goldenRatio = !overlays.goldenRatio))
                }
                OverlayToggleChip("Goldene Spirale", overlays.goldenSpiral) {
                    onUpdate(overlays.copy(goldenSpiral = !overlays.goldenSpiral))
                }
                OverlayToggleChip("9:16 Reels", overlays.reels916) {
                    onUpdate(overlays.copy(reels916 = !overlays.reels916))
                }
                OverlayToggleChip("90% Safe", overlays.centerSafe90) {
                    onUpdate(overlays.copy(centerSafe90 = !overlays.centerSafe90))
                }
                OverlayToggleChip("2.39:1 Cinema", overlays.cinema239) {
                    onUpdate(overlays.copy(cinema239 = !overlays.cinema239))
                }
            }

            if (overlays.anyEnabled()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OverlayToggleChip("Spiegeln H", overlays.flipH) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onUpdate(overlays.copy(flipH = !overlays.flipH))
                    }
                    OverlayToggleChip("Spiegeln V", overlays.flipV) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onUpdate(overlays.copy(flipV = !overlays.flipV))
                    }
                    OverlayToggleChip("Drehen ${overlays.rotationDeg}°", overlays.rotationDeg % 360 != 0) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onUpdate(overlays.copy(rotationDeg = (overlays.rotationDeg + 90) % 360))
                    }
                    if (overlays.hasTransform()) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdate(overlays.resetTransform())
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Ausrichtung zurücksetzen", modifier = Modifier.size(14.dp))
                            Text("Reset", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                // Verschieben X / Y + direkter Zieh-Hinweis
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "X ${(overlays.offsetX * 100f).roundToInt()}%",
                            style = TelemetryTextStyle,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Slider(
                            value = overlays.offsetX.coerceIn(-0.25f, 0.25f),
                            onValueChange = { onUpdate(overlays.copy(offsetX = it.coerceIn(-0.25f, 0.25f))) },
                            valueRange = -0.25f..0.25f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.outline,
                            ),
                            modifier = Modifier.weight(1f).height(26.dp),
                        )
                    }
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Y ${(overlays.offsetY * 100f).roundToInt()}%",
                            style = TelemetryTextStyle,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Slider(
                            value = overlays.offsetY.coerceIn(-0.25f, 0.25f),
                            onValueChange = { onUpdate(overlays.copy(offsetY = it.coerceIn(-0.25f, 0.25f))) },
                            valueRange = -0.25f..0.25f,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.outline,
                            ),
                            modifier = Modifier.weight(1f).height(26.dp),
                        )
                    }
                }
                Text(
                    text = "Tipp: Raster lassen sich auch direkt im Livebild verschieben.",
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun OverlayToggleChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        tween(140),
        label = "ovChipBg",
    )
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(
                1.dp,
                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Belichtungs-Panel OHNE M/A/S/P-Umschaltbuttons (Modus wird automatisch vom Kamera-Wahlrad erkannt!).
 */
@Composable
private fun ImagingEdgeExposurePanel(
    state: CameraState,
    selectedParam: ExposureParam,
    onSelectParam: (ExposureParam) -> Unit,
    onSelectValue: (ExposureParam, String) -> Unit,
    onClose: () -> Unit,
) {
    val wifiStrict = state.activeTransport == ActiveTransportKind.WIFI && state.wifiCapabilitiesKnown
    val writableParams = ExposureParam.entries.filter { param ->
        if (!wifiStrict) {
            true
        } else {
            when (param) {
                ExposureParam.SHUTTER -> state.canSetShutter && state.shutterCandidates.isNotEmpty()
                ExposureParam.APERTURE -> state.canSetAperture && state.apertureCandidates.isNotEmpty()
                ExposureParam.ISO -> state.canSetIso && state.isoCandidates.isNotEmpty()
                ExposureParam.EV -> state.canSetEv && state.evCandidates.isNotEmpty()
            }
        }
    }

    LaunchedEffect(writableParams, selectedParam) {
        if (writableParams.isNotEmpty() && selectedParam !in writableParams) {
            onSelectParam(writableParams.first())
        }
    }

    val activeParam = if (selectedParam in writableParams) selectedParam else writableParams.firstOrNull()
    val candidates = when (activeParam) {
        ExposureParam.SHUTTER -> state.shutterCandidates
        ExposureParam.APERTURE -> state.apertureCandidates
        ExposureParam.ISO -> state.isoCandidates
        ExposureParam.EV -> state.evCandidates
        null -> emptyList()
    }
    val currentVal = when (activeParam) {
        ExposureParam.SHUTTER -> state.shutterSpeed
        ExposureParam.APERTURE -> state.fNumber
        ExposureParam.ISO -> state.iso
        ExposureParam.EV -> state.ev
        null -> ""
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Belichtung",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "Kamera: ${state.cameraModeLabel}",
                            style = TelemetryTextStyle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Belichtung schließen", modifier = Modifier.size(17.dp))
                }
            }

            if (activeParam == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                ) {
                    Text(
                        text = "Im Modus ${state.cameraModeLabel} steuert die ILCE-6600 die Belichtung automatisch.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    writableParams.forEach { param ->
                        val active = activeParam == param
                        val valueLabel = when (param) {
                            ExposureParam.SHUTTER -> state.shutterSpeed
                            ExposureParam.APERTURE -> "F${state.fNumber}"
                            ExposureParam.ISO -> state.iso
                            ExposureParam.EV -> state.ev
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                                .border(
                                    width = if (active) 1.5.dp else 1.dp,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable { onSelectParam(param) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                param.label,
                                fontSize = 10.sp,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                valueLabel,
                                style = TelemetryTextStyle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                val modeCode = state.cameraModeLabel.uppercase()
                val isAuto = !wifiStrict && ((state.exposureMode == ExposureMode.A && activeParam == ExposureParam.SHUTTER) ||
                    (state.exposureMode == ExposureMode.S && activeParam == ExposureParam.APERTURE) ||
                    ((state.exposureMode == ExposureMode.P || modeCode.contains("AUTO") || modeCode == "SCN") &&
                        (activeParam == ExposureParam.SHUTTER || activeParam == ExposureParam.APERTURE)))

                if (isAuto || candidates.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                    ) {
                        Text(
                            text = "Im Kameramodus ${state.cameraModeLabel} regelt die ILCE-6600 ${activeParam.label} automatisch.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 44.dp, height = 60.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                                .clickable {
                                    val rawIdx = candidates.indexOf(currentVal)
                                    val nextIdx = if (rawIdx > 0) rawIdx - 1 else 0
                                    onSelectValue(activeParam, candidates[nextIdx])
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Vorheriger Wert")
                        }

                        ExposureRotaryDial(
                            label = activeParam.label,
                            candidates = candidates,
                            currentValue = currentVal,
                            formatValue = { if (activeParam == ExposureParam.APERTURE) "F$it" else it },
                            onSelectValue = { onSelectValue(activeParam, it) },
                            modifier = Modifier.weight(1f),
                        )

                        Box(
                            modifier = Modifier
                                .size(width = 44.dp, height = 60.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                                .clickable {
                                    val rawIdx = candidates.indexOf(currentVal)
                                    val nextIdx = when {
                                        rawIdx < 0 -> (1).coerceAtMost(candidates.lastIndex)
                                        rawIdx < candidates.lastIndex -> rawIdx + 1
                                        else -> candidates.lastIndex
                                    }
                                    onSelectValue(activeParam, candidates[nextIdx])
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "Nächster Wert")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Kamera-Schnelleinstellungen: Fokusmodus, Messmodus, Weißabgleich, Antrieb, Selbstauslöser & Live-Toggles.
 */
@Composable
private fun CameraOptionsPanel(
    state: CameraState,
    settings: UserSettings,
    onSelectFocusMode: (FocusMode) -> Unit,
    onSelectMeteringMode: (MeteringMode) -> Unit,
    onSelectWhiteBalance: (String) -> Unit,
    onSelectDriveMode: (String) -> Unit,
    onSelectSelfTimer: (Int) -> Unit,
    onToggleFocusFrames: () -> Unit,
    onToggleProxyVideo: () -> Unit,
    onClose: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    fun wbLabel(code: String): String = when (code) {
        "Auto WB" -> "Auto"
        "Daylight" -> "Tageslicht"
        "Shade" -> "Schatten"
        "Cloudy" -> "Bewölkt"
        "Incandescent" -> "Kunstlicht"
        "Fluorescent: Warm White" -> "Leuchtstoff"
        else -> code
    }
    fun driveLabel(code: String): String = when (code) {
        "Single" -> "Einzel"
        "Continuous" -> "Serie"
        "Spd Priority Cont." -> "Serie Hi"
        else -> code
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Kamera-Steuerung",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(9.dp))
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Schließen", modifier = Modifier.size(16.dp))
                }
            }

            val wifiStrict = state.activeTransport == ActiveTransportKind.WIFI && state.wifiCapabilitiesKnown
            val showFocus = (!wifiStrict || state.canSetFocusMode) && state.focusModeCandidates.isNotEmpty()
            val showMetering = state.meteringSupported
            val showWhiteBalance = (!wifiStrict || state.canSetWhiteBalance) && state.whiteBalanceCandidates.isNotEmpty()
            val showDrive = (!wifiStrict || state.canSetDriveMode) && state.driveModeCandidates.isNotEmpty()
            val showTimer = (!wifiStrict || state.canSetSelfTimer) && state.selfTimerCandidates.isNotEmpty()

            // Fokusmodus (nur anzeigen, wenn Kamera über aktuellen Transport unterstützt)
            if (showFocus) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Fokus", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(58.dp))
                    state.focusModeCandidates.forEach { mode ->
                        OverlayToggleChip(mode.code, state.focusMode == mode) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectFocusMode(mode)
                        }
                    }
                }
            }

            // Messmodus (nur anzeigen, wenn tatsächlich steuerbar – z. B. Demo/USB, per ILCE-6600 WLAN ausgeblendet)
            if (showMetering) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Messung", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(58.dp))
                    MeteringMode.entries.forEach { mode ->
                        OverlayToggleChip(mode.label, state.meteringMode == mode) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectMeteringMode(mode)
                        }
                    }
                }
            }

            // Weißabgleich
            if (showWhiteBalance) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("WB", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(58.dp))
                    state.whiteBalanceCandidates.forEach { wb ->
                        OverlayToggleChip(wbLabel(wb), state.whiteBalance == wb) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectWhiteBalance(wb)
                        }
                    }
                }
            }

            // Antrieb & Selbstauslöser (nur steuerbare Optionen anzeigen)
            if (showDrive || showTimer) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showDrive) "Antrieb" else "Timer",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(58.dp),
                    )
                    if (showDrive) {
                        state.driveModeCandidates.forEach { drv ->
                            OverlayToggleChip(driveLabel(drv), state.driveMode == drv) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectDriveMode(drv)
                            }
                        }
                    }
                    if (showTimer) {
                        state.selfTimerCandidates.forEach { sec ->
                            val label = if (sec == 0) "Timer Aus" else "${sec}s"
                            OverlayToggleChip(label, state.selfTimerSec == sec) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectSelfTimer(sec)
                            }
                        }
                    }
                }
            }

            // Live-Monitor Extras: Fokusrahmen spiegeln + Video-Clips (720p/1080p/1080p HQ)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Extras", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(58.dp))
                OverlayToggleChip("AF-Rahmen live", settings.showCameraFocusFrames) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleFocusFrames()
                }
                OverlayToggleChip("${settings.videoProxyQuality.shortLabel} Clips", settings.recordProxyVideo) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleProxyVideo()
                }
            }
        }
    }
}
