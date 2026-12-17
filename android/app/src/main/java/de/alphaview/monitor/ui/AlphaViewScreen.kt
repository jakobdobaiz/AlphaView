package de.alphaview.monitor.ui

import android.content.res.Configuration
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.alphaview.monitor.gpu.MonitorAgslShaders
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.ExposureParam
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.RailSide
import de.alphaview.monitor.model.ShootMode
import de.alphaview.monitor.model.UserSettings
import de.alphaview.monitor.ui.theme.SignalRecRed
import de.alphaview.monitor.ui.theme.TelemetryTextStyle
import kotlinx.coroutines.delay

@Composable
fun AlphaViewScreen(
    cameraState: CameraState,
    settings: UserSettings,
    currentFrame: LiveViewFrame?,
    photoCount: Int,
    cleanMode: Boolean,
    showExposurePanel: Boolean,
    onSetCleanMode: (Boolean) -> Unit,
    onSetShowExposurePanel: (Boolean) -> Unit,
    onSelectShootMode: (ShootMode) -> Unit,
    onToggleRec: () -> Unit,
    onTakePhoto: () -> Unit,
    onSelectExposureValue: (ExposureParam, String) -> Unit,
    onSelectExposureMode: (ExposureMode) -> Unit,
    onTouchAf: (Float, Float) -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleLoupe: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var selectedParam by remember { mutableStateOf(ExposureParam.ISO) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .displayCutoutPadding()
    ) {
        // Kompakte obere Statusleiste mit Foto/Video-Schieber ganz oben links
        AnimatedVisibility(
            visible = !cleanMode,
            enter = expandVertically(tween(180)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(180)),
        ) {
            TopTelemetryBar(
                state = cameraState,
                isPortrait = !isLandscape,
                exposureOpen = showExposurePanel,
                onSelectShootMode = onSelectShootMode,
                onTapConnect = onOpenSettings,
                onTapExposure = { onSetShowExposurePanel(!showExposurePanel) },
            )
        }

        if (isLandscape) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (!cleanMode && settings.railSide == RailSide.LEFT) {
                    LandscapeControlRail(
                        state = cameraState,
                        settings = settings,
                        photoCount = photoCount,
                        exposureOpen = showExposurePanel,
                        onToggleRec = onToggleRec,
                        onTakePhoto = onTakePhoto,
                        onToggleExposure = { onSetShowExposurePanel(!showExposurePanel) },
                        onTogglePeaking = onTogglePeaking,
                        onToggleZebra = onToggleZebra,
                        onToggleMirror = onToggleMirror,
                        onToggleLoupe = onToggleLoupe,
                        onToggleGrid = onToggleGrid,
                        onOpenGallery = onOpenGallery,
                        onEnterCleanMode = { onSetCleanMode(true) },
                        onOpenSettings = onOpenSettings,
                    )
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    LiveViewStage(
                        frame = currentFrame,
                        cameraState = cameraState,
                        settings = settings,
                        cleanMode = cleanMode,
                        onTouchAf = onTouchAf,
                        onExitCleanMode = { onSetCleanMode(false) },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    AnimatedVisibility(
                        visible = !cleanMode && showExposurePanel,
                        enter = slideInVertically { it } + fadeIn(tween(160)),
                        exit = slideOutVertically { it } + fadeOut(tween(140)),
                    ) {
                        ImagingEdgeExposurePanel(
                            state = cameraState,
                            selectedParam = selectedParam,
                            onSelectParam = { selectedParam = it },
                            onSelectMode = onSelectExposureMode,
                            onSelectValue = onSelectExposureValue,
                            onClose = { onSetShowExposurePanel(false) },
                        )
                    }
                }

                if (!cleanMode && settings.railSide == RailSide.RIGHT) {
                    LandscapeControlRail(
                        state = cameraState,
                        settings = settings,
                        photoCount = photoCount,
                        exposureOpen = showExposurePanel,
                        onToggleRec = onToggleRec,
                        onTakePhoto = onTakePhoto,
                        onToggleExposure = { onSetShowExposurePanel(!showExposurePanel) },
                        onTogglePeaking = onTogglePeaking,
                        onToggleZebra = onToggleZebra,
                        onToggleMirror = onToggleMirror,
                        onToggleLoupe = onToggleLoupe,
                        onToggleGrid = onToggleGrid,
                        onOpenGallery = onOpenGallery,
                        onEnterCleanMode = { onSetCleanMode(true) },
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        } else {
            // Google Pixel 7a Hochformat: Symmetrisches, modernes Kamera-Monitor-Layout
            LiveViewStage(
                frame = currentFrame,
                cameraState = cameraState,
                settings = settings,
                cleanMode = cleanMode,
                onTouchAf = onTouchAf,
                onExitCleanMode = { onSetCleanMode(false) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            AnimatedVisibility(
                visible = !cleanMode && showExposurePanel,
                enter = slideInVertically { it } + fadeIn(tween(180)),
                exit = slideOutVertically { it } + fadeOut(tween(150)),
            ) {
                ImagingEdgeExposurePanel(
                    state = cameraState,
                    selectedParam = selectedParam,
                    onSelectParam = { selectedParam = it },
                    onSelectMode = onSelectExposureMode,
                    onSelectValue = onSelectExposureValue,
                    onClose = { onSetShowExposurePanel(false) },
                )
            }

            AnimatedVisibility(
                visible = !cleanMode,
                enter = slideInVertically { it } + fadeIn(tween(180)),
                exit = slideOutVertically { it } + fadeOut(tween(150)),
            ) {
                PortraitBottomDock(
                    state = cameraState,
                    settings = settings,
                    photoCount = photoCount,
                    exposureOpen = showExposurePanel,
                    onToggleRec = onToggleRec,
                    onTakePhoto = onTakePhoto,
                    onToggleExposure = { onSetShowExposurePanel(!showExposurePanel) },
                    onTogglePeaking = onTogglePeaking,
                    onToggleZebra = onToggleZebra,
                    onToggleLoupe = onToggleLoupe,
                    onToggleMirror = onToggleMirror,
                    onToggleGrid = onToggleGrid,
                    onOpenGallery = onOpenGallery,
                    onEnterCleanMode = { onSetCleanMode(true) },
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }
}

/**
 * Kompakter Foto/Video-Schieber (📷 | 🎬) für oben links.
 */
@Composable
private fun CompactShootModeSlider(
    mode: ShootMode,
    isRecording: Boolean,
    onSelect: (ShootMode) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val thumbOffset by animateDpAsState(
        targetValue = if (mode == ShootMode.STILL) 0.dp else 32.dp,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 520f),
        label = "shootSlider",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (mode == ShootMode.MOVIE && isRecording) SignalRecRed else MaterialTheme.colorScheme.primary,
        animationSpec = tween(160),
        label = "shootThumbColor",
    )

    Box(
        modifier = Modifier
            .width(68.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
            .padding(2.dp),
    ) {
        // Gleitender Hintergrund-Schieber
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(32.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(8.dp))
                .background(thumbColor)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(enabled = !isRecording) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(ShootMode.STILL)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = "Fotomodus",
                    tint = if (mode == ShootMode.STILL) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(enabled = !isRecording) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(ShootMode.MOVIE)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Videocam,
                    contentDescription = "Videomodus",
                    tint = if (mode == ShootMode.MOVIE) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun TopTelemetryBar(
    state: CameraState,
    isPortrait: Boolean,
    exposureOpen: Boolean,
    onSelectShootMode: (ShootMode) -> Unit,
    onTapConnect: () -> Unit,
    onTapExposure: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Oben links: Kleiner Foto / Video Schieber
                CompactShootModeSlider(
                    mode = state.shootMode,
                    isRecording = state.isRecording,
                    onSelect = onSelectShootMode,
                )

                // Kamera-Status (antippbar für Schnellverbindung/Setup)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        .clickable(onClick = onTapConnect)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                if (state.connected) MaterialTheme.colorScheme.primary else SignalRecRed
                            )
                    )
                    Text(
                        text = if (isPortrait) "${state.fps} FPS" else "${state.modelName} · ${state.activeTransport.name} · ${state.fps} FPS",
                        style = TelemetryTextStyle,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Spacer(Modifier.weight(1f))

                // Belichtungs-Auslesung (antippbar für Drehregler)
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
                        .clip(RoundedCornerShape(10.dp))
                        .background(expBg)
                        .border(1.dp, expBorder, RoundedCornerShape(10.dp))
                        .clickable(onClick = onTapExposure)
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        state.exposureMode.code,
                        style = TelemetryTextStyle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(state.shutterSpeed, style = TelemetryTextStyle, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    Text("F${state.fNumber}", style = TelemetryTextStyle, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    Text("ISO ${state.iso}", style = TelemetryTextStyle, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    if (!isPortrait) {
                        Text("${state.ev} EV", style = TelemetryTextStyle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                }

                // REC-Timer (nur bei Aufnahme in Signalrot) oder kompakter Akku-Wert
                if (state.isRecording) {
                    val hrs = state.recSeconds / 3600
                    val mins = (state.recSeconds % 3600) / 60
                    val secs = state.recSeconds % 60
                    val timer = "%02d:%02d:%02d".format(hrs, mins, secs)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(SignalRecRed)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Text(timer, style = TelemetryTextStyle, fontSize = 11.sp, color = Color.White, maxLines = 1, softWrap = false)
                    }
                } else if (!isPortrait) {
                    Text(
                        "${state.batteryPercent}%",
                        style = TelemetryTextStyle,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.65f))
            )
        }
    }
}

@Composable
private fun LiveViewStage(
    frame: LiveViewFrame?,
    cameraState: CameraState,
    settings: UserSettings,
    cleanMode: Boolean,
    onTouchAf: (Float, Float) -> Unit,
    onExitCleanMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    var visibleAfTimestamp by remember { mutableStateOf(0L) }
    val afPoint = cameraState.touchAf

    // Blendet den Fokusrahmen sanft nach 2.2 Sekunden aus
    LaunchedEffect(afPoint?.timestampMs) {
        if (afPoint != null) {
            visibleAfTimestamp = afPoint.timestampMs
            delay(2200L)
            if (visibleAfTimestamp == afPoint.timestampMs) {
                visibleAfTimestamp = 0L
            }
        }
    }

    val loupeScale by animateFloatAsState(
        targetValue = if (settings.loupeEnabled) 2.0f else 1.0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f),
        label = "loupeScale",
    )

    Box(
        modifier = modifier
            .background(Color(0xFF0A0D0C))
            .onSizeChanged { stageSize = it }
            .pointerInput(settings.mirrorEnabled, cleanMode, frame) {
                detectTapGestures { offset ->
                    if (cleanMode) {
                        onExitCleanMode()
                    } else if (frame != null) {
                        val rect = MonitorAgslShaders.computeFitImageRect(
                            Size(stageSize.width.toFloat(), stageSize.height.toFloat()),
                            frame.bitmap.width,
                            frame.bitmap.height,
                        )
                        MonitorAgslShaders.tapToCameraNormalized(offset, rect, settings.mirrorEnabled)?.let { pt ->
                            onTouchAf(pt.x, pt.y)
                        }
                    }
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
                    )?.asComposeRenderEffect()
                } else {
                    null
                }
            }

            Image(
                bitmap = frame.bitmap.asImageBitmap(),
                contentDescription = "Sony LiveView",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = (if (settings.mirrorEnabled) -1f else 1f) * loupeScale
                        scaleY = loupeScale
                        renderEffect = effect
                    },
            )

            // Kompositionsraster & Touch-AF Sucherrahmen exakt auf imageRect
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rect = MonitorAgslShaders.computeFitImageRect(size, frame.bitmap.width, frame.bitmap.height)
                if (settings.overlays.ruleOfThirds && rect.width > 0f) {
                    val stroke = 1.4f
                    val col = Color.White.copy(alpha = 0.42f)
                    for (i in 1..2) {
                        val x = rect.left + rect.width * (i / 3f)
                        val y = rect.top + rect.height * (i / 3f)
                        drawLine(col, Offset(x, rect.top), Offset(x, rect.bottom), stroke)
                        drawLine(col, Offset(rect.left, y), Offset(rect.right, y), stroke)
                    }
                }

                // Touch-AF Fokusrahmen
                if (afPoint != null && afPoint.timestampMs == visibleAfTimestamp && rect.width > 0f) {
                    val nx = if (settings.mirrorEnabled) 1f - afPoint.x else afPoint.x
                    val cx = rect.left + rect.width * nx
                    val cy = rect.top + rect.height * afPoint.y
                    val half = 26.dp.toPx()
                    val arm = 10.dp.toPx()
                    val afCol = Color(0xFF8BE2A8)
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
                    text = "Tippe oben links auf Status oder unten auf Setup",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp,
                )
            }
        }

        // Dezenter Hinweis-Indikator für aktive Monitor-Helfer (Schärfe-Rot / Zebra-Überbelichtung)
        if (!cleanMode && (settings.peakingEnabled || settings.zebraEnabled || settings.loupeEnabled)) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (settings.peakingEnabled) {
                    LiveViewOverlayTag(
                        text = "Schärfe ${settings.peakingColor.label}",
                        accentDot = Color(settings.peakingColor.argb),
                    )
                }
                if (settings.zebraEnabled) {
                    LiveViewOverlayTag(
                        text = "Zebra ${settings.zebraLevel.percent}% (Überbelichtung)",
                        accentDot = Color.White,
                    )
                }
                if (settings.loupeEnabled) {
                    LiveViewOverlayTag(
                        text = "Lupe 2×",
                        accentDot = Color(0xFF8BE2A8),
                    )
                }
            }
        }

        if (cleanMode) {
            Button(
                onClick = onExitCleanMode,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .heightIn(min = 46.dp),
            ) {
                Text("UI einblenden", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LiveViewOverlayTag(text: String, accentDot: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(accentDot))
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun LandscapeControlRail(
    state: CameraState,
    settings: UserSettings,
    photoCount: Int,
    exposureOpen: Boolean,
    onToggleRec: () -> Unit,
    onTakePhoto: () -> Unit,
    onToggleExposure: () -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleLoupe: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenGallery: () -> Unit,
    onEnterCleanMode: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(188.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.background)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Button(
                onClick = onToggleRec,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(50.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isRecording) SignalRecRed else MaterialTheme.colorScheme.surface,
                    contentColor = if (state.isRecording) Color.White else MaterialTheme.colorScheme.onSurface,
                ),
                contentPadding = PaddingValues(4.dp),
            ) {
                Icon(
                    if (state.isRecording) Icons.Rounded.Stop else Icons.Rounded.Videocam,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(if (state.isRecording) "STOPP" else "REC", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
            Button(
                onClick = onTakePhoto,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(50.dp),
                contentPadding = PaddingValues(4.dp),
            ) {
                Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Foto", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }

        RailRow("Belicht.", Icons.Rounded.Tune, onToggleExposure, "Schärfe", Icons.Rounded.CenterFocusStrong, onTogglePeaking, leftActive = exposureOpen, rightActive = settings.peakingEnabled)
        RailRow("Zebra", Icons.Rounded.WbSunny, onToggleZebra, "Lupe 2×", Icons.Rounded.ZoomIn, onToggleLoupe, leftActive = settings.zebraEnabled, rightActive = settings.loupeEnabled)
        RailRow("Spiegel", Icons.Rounded.Flip, onToggleMirror, "Raster", Icons.Rounded.GridOn, onToggleGrid, leftActive = settings.mirrorEnabled, rightActive = settings.overlays.ruleOfThirds)
        Spacer(Modifier.weight(1f))
        RailRow("Galerie ($photoCount)", Icons.Rounded.PhotoLibrary, onOpenGallery, "Clean", Icons.Rounded.VisibilityOff, onEnterCleanMode)
        OutlinedButton(
            onClick = onOpenSettings,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(44.dp),
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Verbindung & Setup", fontSize = 12.sp, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun RailRow(
    leftLabel: String,
    leftIcon: ImageVector,
    onLeft: () -> Unit,
    rightLabel: String,
    rightIcon: ImageVector,
    onRight: () -> Unit,
    leftActive: Boolean = false,
    rightActive: Boolean = false,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        ToolTile(
            label = leftLabel,
            icon = leftIcon,
            active = leftActive,
            onClick = onLeft,
            modifier = Modifier.weight(1f).height(46.dp),
        )
        ToolTile(
            label = rightLabel,
            icon = rightIcon,
            active = rightActive,
            onClick = onRight,
            modifier = Modifier.weight(1f).height(46.dp),
        )
    }
}

@Composable
private fun ToolTile(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlightColor: Color = MaterialTheme.colorScheme.primary,
) {
    val bg by animateColorAsState(
        if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        tween(150),
        label = "toolBg",
    )
    val border by animateColorAsState(
        if (active) highlightColor else MaterialTheme.colorScheme.outline,
        tween(150),
        label = "toolBorder",
    )
    val fg by animateColorAsState(
        if (active) highlightColor else MaterialTheme.colorScheme.onSurface,
        tween(150),
        label = "toolFg",
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Modernes, symmetrisches Hochformat-Bedienfeld für das Google Pixel 7a:
 * - Zeile 1: Alle 5 Monitor-Helfer direkt erreichbar (Schärfe-Rot, Zebra, Lupe 2×, Spiegel, Raster)
 * - Zeile 2: Daumenfreundliche Hauptleiste mit zentralem, modernem Auslöser (passt sich Foto/Video-Schieber an)
 */
@Composable
private fun PortraitBottomDock(
    state: CameraState,
    settings: UserSettings,
    photoCount: Int,
    exposureOpen: Boolean,
    onToggleRec: () -> Unit,
    onTakePhoto: () -> Unit,
    onToggleExposure: () -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleLoupe: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleGrid: () -> Unit,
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

    val isVideoPrimary = state.shootMode == ShootMode.MOVIE || state.isRecording

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .border(width = 0.dp, color = Color.Transparent),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Zeile 1: 5 Monitor-Helfer (inkl. Schärfe-Rot direkt im Hochformat!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ToolTile(
                    label = "Schärfe",
                    icon = Icons.Rounded.CenterFocusStrong,
                    active = settings.peakingEnabled,
                    highlightColor = Color(0xFFD93025),
                    onClick = onTogglePeaking,
                    modifier = Modifier.weight(1f).height(46.dp),
                )
                ToolTile(
                    label = "Zebra",
                    icon = Icons.Rounded.WbSunny,
                    active = settings.zebraEnabled,
                    onClick = onToggleZebra,
                    modifier = Modifier.weight(1f).height(46.dp),
                )
                ToolTile(
                    label = "Lupe 2×",
                    icon = Icons.Rounded.ZoomIn,
                    active = settings.loupeEnabled,
                    onClick = onToggleLoupe,
                    modifier = Modifier.weight(1f).height(46.dp),
                )
                ToolTile(
                    label = "Spiegel",
                    icon = Icons.Rounded.Flip,
                    active = settings.mirrorEnabled,
                    onClick = onToggleMirror,
                    modifier = Modifier.weight(1f).height(46.dp),
                )
                ToolTile(
                    label = "Raster",
                    icon = Icons.Rounded.GridOn,
                    active = settings.overlays.ruleOfThirds,
                    onClick = onToggleGrid,
                    modifier = Modifier.weight(1f).height(46.dp),
                )
            }

            // Zeile 2: Symmetrische Hauptleiste mit zentralem Auslöser
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolTile(
                    label = "Belicht.",
                    icon = Icons.Rounded.Tune,
                    active = exposureOpen,
                    onClick = onToggleExposure,
                    modifier = Modifier.weight(1f).height(54.dp),
                )
                ToolTile(
                    label = if (photoCount > 0) "Fotos ($photoCount)" else "Galerie",
                    icon = Icons.Rounded.PhotoLibrary,
                    active = false,
                    onClick = onOpenGallery,
                    modifier = Modifier.weight(1f).height(54.dp),
                )

                // Zentraler moderner Kamera-Auslöser (passt sich Foto / Video Modus an)
                Box(
                    modifier = Modifier
                        .size(62.dp)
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
                                state.isRecording -> SignalRecRed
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
                    Icon(
                        imageVector = when {
                            state.isRecording -> Icons.Rounded.Stop
                            isVideoPrimary -> Icons.Rounded.Videocam
                            else -> Icons.Rounded.CameraAlt
                        },
                        contentDescription = if (isVideoPrimary) "Videoaufnahme starten oder stoppen" else "Foto auslösen",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }

                ToolTile(
                    label = "Clean",
                    icon = Icons.Rounded.VisibilityOff,
                    active = false,
                    onClick = onEnterCleanMode,
                    modifier = Modifier.weight(1f).height(54.dp),
                )
                ToolTile(
                    label = "Setup",
                    icon = Icons.Rounded.Settings,
                    active = false,
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f).height(54.dp),
                )
            }
        }
    }
}

@Composable
private fun ImagingEdgeExposurePanel(
    state: CameraState,
    selectedParam: ExposureParam,
    onSelectParam: (ExposureParam) -> Unit,
    onSelectMode: (ExposureMode) -> Unit,
    onSelectValue: (ExposureParam, String) -> Unit,
    onClose: () -> Unit,
) {
    val candidates = when (selectedParam) {
        ExposureParam.SHUTTER -> state.shutterCandidates
        ExposureParam.APERTURE -> state.apertureCandidates
        ExposureParam.ISO -> state.isoCandidates
        ExposureParam.EV -> state.evCandidates
    }
    val currentVal = when (selectedParam) {
        ExposureParam.SHUTTER -> state.shutterSpeed
        ExposureParam.APERTURE -> state.fNumber
        ExposureParam.ISO -> state.iso
        ExposureParam.EV -> state.ev
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .border(0.dp, Color.Transparent),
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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExposureMode.entries.forEach { m ->
                        val active = state.exposureMode == m
                        Box(
                            modifier = Modifier
                                .height(36.dp)
                                .width(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                                .border(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                                .clickable { onSelectMode(m) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                m.code,
                                style = TelemetryTextStyle,
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Belichtung schließen", modifier = Modifier.size(18.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                ExposureParam.entries.forEach { param ->
                    val active = selectedParam == param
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

            val isAuto = (state.exposureMode == ExposureMode.A && selectedParam == ExposureParam.SHUTTER) ||
                (state.exposureMode == ExposureMode.S && selectedParam == ExposureParam.APERTURE) ||
                (state.exposureMode == ExposureMode.P && (selectedParam == ExposureParam.SHUTTER || selectedParam == ExposureParam.APERTURE))

            if (isAuto) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Im Modus ${state.exposureMode.code} steuert die Kamera ${selectedParam.label} automatisch.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onSelectMode(ExposureMode.M) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Text("Auf M", fontSize = 12.sp, maxLines = 1)
                    }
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
                                val idx = candidates.indexOf(currentVal)
                                if (idx > 0) onSelectValue(selectedParam, candidates[idx - 1])
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Vorheriger Wert")
                    }

                    ExposureRotaryDial(
                        label = selectedParam.label,
                        candidates = candidates,
                        currentValue = currentVal,
                        formatValue = { if (selectedParam == ExposureParam.APERTURE) "F$it" else it },
                        onSelectValue = { onSelectValue(selectedParam, it) },
                        modifier = Modifier.weight(1f),
                    )

                    Box(
                        modifier = Modifier
                            .size(width = 44.dp, height = 60.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                            .clickable {
                                val idx = candidates.indexOf(currentVal)
                                if (idx in 0 until candidates.lastIndex) onSelectValue(selectedParam, candidates[idx + 1])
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
