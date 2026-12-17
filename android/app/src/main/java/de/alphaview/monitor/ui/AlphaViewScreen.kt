package de.alphaview.monitor.ui

import android.content.res.Configuration
import android.os.Build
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.alphaview.monitor.gpu.MonitorAgslShaders
import de.alphaview.monitor.model.CameraState
import de.alphaview.monitor.model.ExposureMode
import de.alphaview.monitor.model.ExposureParam
import de.alphaview.monitor.model.LiveViewFrame
import de.alphaview.monitor.model.RailSide
import de.alphaview.monitor.model.UserSettings
import de.alphaview.monitor.ui.theme.SignalRecRed
import de.alphaview.monitor.ui.theme.TelemetryTextStyle

@Composable
fun AlphaViewScreen(
    cameraState: CameraState,
    settings: UserSettings,
    currentFrame: LiveViewFrame?,
    photoCount: Int,
    snackbarHostState: SnackbarHostState,
    onToggleRec: () -> Unit,
    onTakePhoto: () -> Unit,
    onSelectExposureValue: (ExposureParam, String) -> Unit,
    onSelectExposureMode: (ExposureMode) -> Unit,
    onTouchAf: (Float, Float) -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleLoupe: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var cleanMode by remember { mutableStateOf(false) }
    var showExposurePanel by remember { mutableStateOf(false) }
    var selectedParam by remember { mutableStateOf(ExposureParam.ISO) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .displayCutoutPadding()
        ) {
            if (!cleanMode) {
                TopTelemetryBar(
                    state = cameraState,
                    onTapConnect = onOpenSettings,
                    onTapExposure = { showExposurePanel = !showExposurePanel },
                )
            }

            if (isLandscape) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (!cleanMode && settings.railSide == RailSide.LEFT) {
                        LandscapeControlRail(
                            state = cameraState,
                            settings = settings,
                            photoCount = photoCount,
                            onToggleRec = onToggleRec,
                            onTakePhoto = onTakePhoto,
                            onToggleExposure = { showExposurePanel = !showExposurePanel },
                            onTogglePeaking = onTogglePeaking,
                            onToggleZebra = onToggleZebra,
                            onToggleMirror = onToggleMirror,
                            onToggleLoupe = onToggleLoupe,
                            onOpenGallery = onOpenGallery,
                            onEnterCleanMode = { cleanMode = true },
                            onOpenSettings = onOpenSettings,
                        )
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        LiveViewStage(
                            frame = currentFrame,
                            settings = settings,
                            cleanMode = cleanMode,
                            onTouchAf = onTouchAf,
                            onExitCleanMode = { cleanMode = false },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                        if (!cleanMode && showExposurePanel) {
                            ImagingEdgeExposurePanel(
                                state = cameraState,
                                selectedParam = selectedParam,
                                onSelectParam = { selectedParam = it },
                                onSelectMode = onSelectExposureMode,
                                onSelectValue = onSelectExposureValue,
                            )
                        }
                    }

                    if (!cleanMode && settings.railSide == RailSide.RIGHT) {
                        LandscapeControlRail(
                            state = cameraState,
                            settings = settings,
                            photoCount = photoCount,
                            onToggleRec = onToggleRec,
                            onTakePhoto = onTakePhoto,
                            onToggleExposure = { showExposurePanel = !showExposurePanel },
                            onTogglePeaking = onTogglePeaking,
                            onToggleZebra = onToggleZebra,
                            onToggleMirror = onToggleMirror,
                            onToggleLoupe = onToggleLoupe,
                            onOpenGallery = onOpenGallery,
                            onEnterCleanMode = { cleanMode = true },
                            onOpenSettings = onOpenSettings,
                        )
                    }
                }
            } else {
                // Portrait (Google Pixel 7a Hochformat): Daumenfreundliche Bottom-Dock-Leiste
                LiveViewStage(
                    frame = currentFrame,
                    settings = settings,
                    cleanMode = cleanMode,
                    onTouchAf = onTouchAf,
                    onExitCleanMode = { cleanMode = false },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                if (!cleanMode && showExposurePanel) {
                    ImagingEdgeExposurePanel(
                        state = cameraState,
                        selectedParam = selectedParam,
                        onSelectParam = { selectedParam = it },
                        onSelectMode = onSelectExposureMode,
                        onSelectValue = onSelectExposureValue,
                    )
                }
                if (!cleanMode) {
                    PortraitBottomDock(
                        state = cameraState,
                        photoCount = photoCount,
                        onToggleRec = onToggleRec,
                        onTakePhoto = onTakePhoto,
                        onToggleExposure = { showExposurePanel = !showExposurePanel },
                        onOpenGallery = onOpenGallery,
                        onEnterCleanMode = { cleanMode = true },
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun TopTelemetryBar(
    state: CameraState,
    onTapConnect: () -> Unit,
    onTapExposure: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${state.modelName} · ${state.activeTransport.name} · ${state.fps} FPS",
                style = TelemetryTextStyle,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp))
                    .clickable(onClick = onTapConnect)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )

            Row(
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp))
                    .clickable(onClick = onTapExposure)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(state.exposureMode.code, style = TelemetryTextStyle, color = MaterialTheme.colorScheme.primary)
                Text(state.shutterSpeed, style = TelemetryTextStyle)
                Text("F${state.fNumber}", style = TelemetryTextStyle)
                Text("ISO ${state.iso}", style = TelemetryTextStyle)
                Text("${state.ev} EV", style = TelemetryTextStyle)
            }

            if (state.isRecording) {
                val hrs = state.recSeconds / 3600
                val mins = (state.recSeconds % 3600) / 60
                val secs = state.recSeconds % 60
                val timer = "%02d:%02d:%02d".format(hrs, mins, secs)
                Box(
                    modifier = Modifier
                        .background(SignalRecRed, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("REC $timer", style = TelemetryTextStyle, color = Color.White)
                }
            } else {
                Text("${state.batteryPercent}%", style = TelemetryTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LiveViewStage(
    frame: LiveViewFrame?,
    settings: UserSettings,
    cleanMode: Boolean,
    onTouchAf: (Float, Float) -> Unit,
    onExitCleanMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var stageSize by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = modifier
            .background(Color(0xFF090B0E))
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
                        scaleX = if (settings.mirrorEnabled) -1f else 1f
                        renderEffect = effect
                    },
            )

            // Compositional Overlays bound strictly to imageRect
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rect = MonitorAgslShaders.computeFitImageRect(size, frame.bitmap.width, frame.bitmap.height)
                if (settings.overlays.ruleOfThirds && rect.width > 0f) {
                    val stroke = 1.5f
                    val col = Color.White.copy(alpha = 0.45f)
                    for (i in 1..2) {
                        val x = rect.left + rect.width * (i / 3f)
                        val y = rect.top + rect.height * (i / 3f)
                        drawLine(col, Offset(x, rect.top), Offset(x, rect.bottom), stroke)
                        drawLine(col, Offset(rect.left, y), Offset(rect.right, y), stroke)
                    }
                }
            }
        }

        if (cleanMode) {
            Button(
                onClick = onExitCleanMode,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .heightIn(min = 48.dp),
            ) {
                Text("UI einblenden")
            }
        }
    }
}

@Composable
private fun LandscapeControlRail(
    state: CameraState,
    settings: UserSettings,
    photoCount: Int,
    onToggleRec: () -> Unit,
    onTakePhoto: () -> Unit,
    onToggleExposure: () -> Unit,
    onTogglePeaking: () -> Unit,
    onToggleZebra: () -> Unit,
    onToggleMirror: () -> Unit,
    onToggleLoupe: () -> Unit,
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
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onToggleRec,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isRecording) SignalRecRed else MaterialTheme.colorScheme.surface,
                    contentColor = if (state.isRecording) Color.White else MaterialTheme.colorScheme.onSurface,
                ),
                contentPadding = PaddingValues(4.dp),
            ) {
                Text(if (state.isRecording) "STOPP" else "REC", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Button(
                onClick = onTakePhoto,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                contentPadding = PaddingValues(4.dp),
            ) {
                Text("Foto", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }

        RailRow("Belicht.", onToggleExposure, "Peaking", onTogglePeaking, rightActive = settings.peakingEnabled)
        RailRow("Zebra", onToggleZebra, "Lupe 2×", onToggleLoupe, leftActive = settings.zebraEnabled, rightActive = settings.loupeEnabled)
        RailRow("Spiegel", onToggleMirror, "Galerie ($photoCount)", onOpenGallery, leftActive = settings.mirrorEnabled)
        Spacer(Modifier.weight(1f))
        RailRow("Clean", onEnterCleanMode, "Setup", onOpenSettings)
    }
}

@Composable
private fun RailRow(
    leftLabel: String,
    onLeft: () -> Unit,
    rightLabel: String,
    onRight: () -> Unit,
    leftActive: Boolean = false,
    rightActive: Boolean = false,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onLeft,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (leftActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            ),
            contentPadding = PaddingValues(4.dp),
        ) {
            Text(leftLabel, fontSize = 12.sp, maxLines = 1)
        }
        OutlinedButton(
            onClick = onRight,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = if (rightActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            ),
            contentPadding = PaddingValues(4.dp),
        ) {
            Text(rightLabel, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
private fun PortraitBottomDock(
    state: CameraState,
    photoCount: Int,
    onToggleRec: () -> Unit,
    onTakePhoto: () -> Unit,
    onToggleExposure: () -> Unit,
    onOpenGallery: () -> Unit,
    onEnterCleanMode: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedButton(onClick = onToggleExposure, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(2.dp)) {
            Text("Belicht.", fontSize = 11.sp)
        }
        Button(onClick = onTakePhoto, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(2.dp)) {
            Text("Foto", fontSize = 11.sp)
        }
        Button(
            onClick = onToggleRec,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isRecording) SignalRecRed else MaterialTheme.colorScheme.surface,
                contentColor = if (state.isRecording) Color.White else MaterialTheme.colorScheme.onSurface,
            ),
            contentPadding = PaddingValues(2.dp),
        ) {
            Text(if (state.isRecording) "STOPP" else "REC", fontSize = 11.sp)
        }
        OutlinedButton(onClick = onOpenGallery, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(2.dp)) {
            Text("Fotos($photoCount)", fontSize = 11.sp)
        }
        OutlinedButton(onClick = onEnterCleanMode, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(2.dp)) {
            Text("Clean", fontSize = 11.sp)
        }
        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(2.dp)) {
            Text("Setup", fontSize = 11.sp)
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
) {
    val listState = rememberLazyListState()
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

    LaunchedEffect(selectedParam, currentVal) {
        val idx = candidates.indexOf(currentVal)
        if (idx >= 0) listState.animateScrollToItem((idx - 2).coerceAtLeast(0))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ExposureMode.entries.forEach { m ->
                OutlinedButton(
                    onClick = { onSelectMode(m) },
                    modifier = Modifier.heightIn(min = 44.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (state.exposureMode == m) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        contentColor = if (state.exposureMode == m) Color.White else MaterialTheme.colorScheme.onSurface,
                    ),
                ) { Text(m.code, style = TelemetryTextStyle) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            ExposureParam.entries.forEach { param ->
                val valueLabel = when (param) {
                    ExposureParam.SHUTTER -> state.shutterSpeed
                    ExposureParam.APERTURE -> "F${state.fNumber}"
                    ExposureParam.ISO -> state.iso
                    ExposureParam.EV -> state.ev
                }
                OutlinedButton(
                    onClick = { onSelectParam(param) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (selectedParam == param) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    ),
                    contentPadding = PaddingValues(4.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(param.label, fontSize = 11.sp)
                        Text(valueLabel, style = TelemetryTextStyle)
                    }
                }
            }
        }

        val isAuto = (state.exposureMode == ExposureMode.A && selectedParam == ExposureParam.SHUTTER) ||
            (state.exposureMode == ExposureMode.S && selectedParam == ExposureParam.APERTURE) ||
            (state.exposureMode == ExposureMode.P && (selectedParam == ExposureParam.SHUTTER || selectedParam == ExposureParam.APERTURE))

        if (isAuto) {
            Text(
                text = "Im Modus ${state.exposureMode.code} steuert die ILCE-6600 ${selectedParam.label} automatisch.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val idx = candidates.indexOf(currentVal)
                        if (idx > 0) onSelectValue(selectedParam, candidates[idx - 1])
                    },
                    modifier = Modifier.size(48.dp),
                    contentPadding = PaddingValues(0.dp),
                ) { Text("‹", fontSize = 20.sp) }

                ExposureRotaryDial(
                    label = selectedParam.label,
                    candidates = candidates,
                    currentValue = currentVal,
                    formatValue = { if (selectedParam == ExposureParam.APERTURE) "F$it" else it },
                    onSelectValue = { onSelectValue(selectedParam, it) },
                    modifier = Modifier.weight(1f),
                )

                OutlinedButton(
                    onClick = {
                        val idx = candidates.indexOf(currentVal)
                        if (idx in 0 until candidates.lastIndex) onSelectValue(selectedParam, candidates[idx + 1])
                    },
                    modifier = Modifier.size(48.dp),
                    contentPadding = PaddingValues(0.dp),
                ) { Text("›", fontSize = 20.sp) }
            }
        }
    }
}
