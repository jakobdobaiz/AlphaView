package de.alphaview.monitor.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import de.alphaview.monitor.model.CachedPhoto
import de.alphaview.monitor.model.CachedVideoClip
import de.alphaview.monitor.model.CameraSdMediaItem
import de.alphaview.monitor.model.CameraSdScanResult
import de.alphaview.monitor.model.GalleryViewMode
import de.alphaview.monitor.ui.theme.SignalRecRed
import de.alphaview.monitor.ui.theme.TelemetryTextStyle
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Hochreaktiver, butterweicher 60-FPS Kamera-Drehregler (Wisch-Skala) für Zeit, Blende, ISO & EV:
 * - Kontinuierliches Mitgleiten aller Skalenstriche & Nachbarwerte direkt unter dem Daumen
 * - Schnelles Ansprechverhalten + Trägheits-Fling bei raschem Wischen
 * - Federweiches Einrasten (Spring) mit haptischem Klick – KEIN Zurückspringen während des Wischens!
 */
@Composable
fun ExposureRotaryDial(
    label: String,
    candidates: List<String>,
    currentValue: String,
    formatValue: (String) -> String,
    onSelectValue: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (candidates.isEmpty()) return

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val slotWidthPx = with(density) { 64.dp.toPx() }
    val dragStepPx = with(density) { 34.dp.toPx() } // Angenehm schnell & präzise auf Pixel 7a

    val externalIndex = candidates.indexOf(currentValue).coerceIn(0, candidates.lastIndex)
    val scrollPos = remember(label, candidates.size) { Animatable(externalIndex.toFloat()) }
    var isDragging by remember(label) { mutableStateOf(false) }
    var lastEmittedIdx by remember(label, candidates.size) { mutableIntStateOf(externalIndex) }
    var boxWidthPx by remember { mutableFloatStateOf(300f) }

    val latestCandidates by rememberUpdatedState(candidates)
    val latestOnSelect by rememberUpdatedState(onSelectValue)

    // Externe Änderungen (z. B. Pfeiltasten oder Kamera-Feedback) sanft animieren, aber NIE während des Ziehens!
    LaunchedEffect(externalIndex, label) {
        if (!isDragging && abs(scrollPos.value - externalIndex.toFloat()) > 0.05f) {
            lastEmittedIdx = externalIndex
            scrollPos.animateTo(
                targetValue = externalIndex.toFloat(),
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    val borderColor by animateColorAsState(
        targetValue = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        animationSpec = tween(140),
        label = "dialBorder",
    )
    val accentColor = MaterialTheme.colorScheme.primary
    val accentSoft = MaterialTheme.colorScheme.primaryContainer
    val surfaceColor = MaterialTheme.colorScheme.surface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .height(60.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(surfaceColor)
            .border(1.2.dp, borderColor, RoundedCornerShape(14.dp))
            .onSizeChanged { boxWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(label, candidates.size) {
                detectTapGestures { offset ->
                    val relX = offset.x - (boxWidthPx / 2f)
                    val deltaSlots = (relX / slotWidthPx).roundToInt()
                    if (deltaSlots != 0) {
                        val targetIdx = (scrollPos.value.roundToInt() + deltaSlots)
                            .coerceIn(0, latestCandidates.lastIndex)
                        lastEmittedIdx = targetIdx
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnSelect(latestCandidates[targetIdx])
                        scope.launch {
                            scrollPos.animateTo(
                                targetIdx.toFloat(),
                                spring(dampingRatio = 0.85f, stiffness = 480f),
                            )
                        }
                    }
                }
            }
            .pointerInput(label, candidates.size) {
                val velocityTracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        velocityTracker.resetTracking()
                        scope.launch { scrollPos.stop() }
                    },
                    onDragCancel = {
                        isDragging = false
                        val snapIdx = scrollPos.value.roundToInt().coerceIn(0, latestCandidates.lastIndex)
                        scope.launch {
                            scrollPos.animateTo(
                                snapIdx.toFloat(),
                                spring(dampingRatio = 0.84f, stiffness = 460f),
                            )
                        }
                    },
                    onDragEnd = {
                        val vx = velocityTracker.calculateVelocity().x
                        // Sanfte Trägheit bei schnellem Wischen (bis zu ±6 Stufen pro Schwung)
                        val momentumSteps = ((-vx / dragStepPx) * 0.14f).coerceIn(-6f, 6f)
                        val targetIdx = (scrollPos.value + momentumSteps)
                            .roundToInt()
                            .coerceIn(0, latestCandidates.lastIndex)
                        if (targetIdx != lastEmittedIdx) {
                            lastEmittedIdx = targetIdx
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnSelect(latestCandidates[targetIdx])
                        }
                        scope.launch {
                            scrollPos.animateTo(
                                targetValue = targetIdx.toFloat(),
                                animationSpec = spring(
                                    dampingRatio = 0.82f,
                                    stiffness = 440f,
                                ),
                            )
                            isDragging = false
                        }
                    },
                ) { change, dragAmount ->
                    change.consume()
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    // Nach links wischen bewegt Skala nach links -> höherer Index (+1)
                    val deltaIndex = -dragAmount / dragStepPx
                    val nextPos = (scrollPos.value + deltaIndex)
                        .coerceIn(0f, latestCandidates.lastIndex.toFloat())
                    scope.launch { scrollPos.snapTo(nextPos) }
                    val nearestIdx = nextPos.roundToInt().coerceIn(0, latestCandidates.lastIndex)
                    if (nearestIdx != lastEmittedIdx) {
                        lastEmittedIdx = nearestIdx
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnSelect(latestCandidates[nearestIdx])
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val pos = scrollPos.value

        // Bewegliche Rändel-Skala + Mittelmarkierung
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerX = size.width / 2f
            val highlightHalfW = 35.dp.toPx()

            // Aktives Mittelfeld
            drawRect(
                color = accentSoft.copy(alpha = if (isDragging) 0.9f else 0.72f),
                topLeft = Offset(centerX - highlightHalfW, 0f),
                size = Size(highlightHalfW * 2f, size.height),
            )

            // Gleitende Skalenstriche (4 Unterteilungen pro Stufe)
            val subTicks = 4
            val subSpacing = slotWidthPx / subTicks
            val visibleSlots = ((size.width / slotWidthPx) / 2f).toInt() + 2
            val minSlot = (pos.toInt() - visibleSlots).coerceAtLeast(0)
            val maxSlot = (pos.toInt() + visibleSlots).coerceAtMost(candidates.lastIndex)

            for (slot in minSlot..maxSlot) {
                val baseOffsetX = centerX + (slot - pos) * slotWidthPx
                val isNearest = abs(slot - pos) < 0.35f
                drawLine(
                    color = if (isNearest) accentColor else mutedColor.copy(alpha = 0.5f),
                    start = Offset(baseOffsetX, 3.dp.toPx()),
                    end = Offset(baseOffsetX, if (isNearest) 13.dp.toPx() else 9.dp.toPx()),
                    strokeWidth = if (isNearest) 2.2.dp.toPx() else 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                if (slot < candidates.lastIndex) {
                    for (sub in 1 until subTicks) {
                        val subX = baseOffsetX + sub * subSpacing
                        if (subX in 0f..size.width) {
                            drawLine(
                                color = mutedColor.copy(alpha = 0.28f),
                                start = Offset(subX, 3.dp.toPx()),
                                end = Offset(subX, 7.dp.toPx()),
                                strokeWidth = 1.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }

            // Feste salbeigrüne Zeigernadel oben & unten
            drawLine(
                color = accentColor,
                start = Offset(centerX, 0f),
                end = Offset(centerX, 11.dp.toPx()),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = accentColor,
                start = Offset(centerX, size.height - 8.dp.toPx()),
                end = Offset(centerX, size.height),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        // Flüssig gleitende Werte-Labels direkt synchron zur Scroll-Position
        val centerIdx = pos.roundToInt().coerceIn(0, candidates.lastIndex)
        val startIdx = (centerIdx - 3).coerceAtLeast(0)
        val endIdx = (centerIdx + 3).coerceAtMost(candidates.lastIndex)

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            for (idx in startIdx..endIdx) {
                val offsetPx = ((idx - pos) * slotWidthPx).roundToInt()
                val dist = abs(idx - pos)
                val alpha = (1f - dist * 0.34f).coerceIn(0.18f, 1f)
                val isCenter = dist < 0.45f
                Text(
                    text = formatValue(candidates[idx]),
                    style = TelemetryTextStyle,
                    fontSize = if (isCenter) 15.sp else 12.sp,
                    fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCenter) accentColor else mutedColor.copy(alpha = alpha),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .offset { IntOffset(offsetPx, 4) }
                        .padding(top = 6.dp),
                )
            }
        }

        // Sanfte Rand-Ausblendung links/rechts für hochwertigen Skalen-Look
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(26.dp)
                .background(Brush.horizontalGradient(listOf(surfaceColor, Color.Transparent)))
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(26.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, surfaceColor)))
        )
    }
}

@Composable
private fun CachedPhotoImage(
    file: File,
    contentDescription: String,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    val imageBitmap = remember(file.absolutePath, file.lastModified()) {
        if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
        } else {
            null
        }
    }
    if (imageBitmap != null) {
        Image(
            bitmap = imageBitmap,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier.background(Color(0xFF1A1E1C)), contentAlignment = Alignment.Center) {
            Text("Vorschau lädt…", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun CameraSdThumbImage(
    item: CameraSdMediaItem,
    onLoadThumbnail: suspend (CameraSdMediaItem) -> Bitmap?,
    modifier: Modifier = Modifier,
) {
    var bitmap by remember(item.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.uri) {
        bitmap = onLoadThumbnail(item)
    }
    val bmp = bitmap
    if (bmp != null && !bmp.isRecycled) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier.background(Color(0xFF1A1F1D)), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (item.kind == "movie") Icons.Rounded.Videocam else Icons.Rounded.Photo,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.45f),
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

@Composable
private fun CameraSdThumbImage(
    item: CameraSdMediaItem,
    onLoadThumbnail: suspend (CameraSdMediaItem) -> Bitmap?,
    modifier: Modifier = Modifier,
) {
    var bmp by remember(item.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.uri) {
        bmp = onLoadThumbnail(item)
    }
    Box(
        modifier = modifier.background(Color(0xFF141815)),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bmp
        if (loaded != null && !loaded.isRecycled) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = if (item.kind == "movie") Icons.Rounded.Videocam else Icons.Rounded.Photo,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.42f),
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

/**
 * Galerie-Ansicht mit 4 Modi (Gitter | Vorschau | Einzel | Liste) +
 * Long-Press Mehrfachauswahl + kompletter Kamera-SD-Galerie (USB-MTP & WLAN „An Smartphone senden“).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryBrowserSheet(
    photos: List<CachedPhoto>,
    videos: List<CachedVideoClip>,
    viewMode: GalleryViewMode,
    initialTab: Int = 0,
    sdAutoScanTick: Int = 0,
    onChangeViewMode: (GalleryViewMode) -> Unit,
    onSaveHq: (CachedPhoto) -> Unit,
    onSaveMultipleHq: (List<CachedPhoto>) -> Unit,
    onShareMultiple: (List<CachedPhoto>) -> Unit,
    onDeletePhoto: (String) -> Unit,
    onDeleteMultiple: (Set<String>) -> Unit,
    onSaveVideo: (CachedVideoClip) -> Unit,
    onShareVideo: (CachedVideoClip) -> Unit,
    onDeleteVideo: (String) -> Unit,
    onScanCameraSd: suspend () -> CameraSdScanResult,
    onLoadCameraSdThumbnail: suspend (CameraSdMediaItem) -> Bitmap?,
    onDownloadCameraSdItem: suspend (CameraSdMediaItem, Boolean, (Int) -> Unit) -> Boolean,
    onClose: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var mediaTab by remember { mutableStateOf(initialTab.coerceIn(0, 2)) } // 0 = Fotos, 1 = Videos, 2 = Kamera-SD
    var playingVideo by remember { mutableStateOf<CachedVideoClip?>(null) }
    var selectedId by remember(photos) { mutableStateOf(photos.firstOrNull()?.id) }
    var multiSelectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sdLoading by remember { mutableStateOf(false) }
    var sdResult by remember { mutableStateOf<CameraSdScanResult?>(null) }
    var sdFilter by remember { mutableStateOf(0) } // 0 = Alle, 1 = Fotos, 2 = Videos
    var sdGridMode by remember { mutableStateOf(true) }
    var sdSelectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sdCompletedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sdAutoSaveGallery by remember { mutableStateOf(true) }
    var transferJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var downloadingUri by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var queueIndex by remember { mutableIntStateOf(0) }
    var queueTotal by remember { mutableIntStateOf(0) }
    val selectionMode = mediaTab == 0 && multiSelectedIds.isNotEmpty()
    val activePhoto = photos.firstOrNull { it.id == selectedId } ?: photos.firstOrNull()

    // Bei automatischer USB-MTP-Erkennung direkt auf Kamera-SD wechseln und sofort auslesen
    LaunchedEffect(initialTab, sdAutoScanTick) {
        if (initialTab == 2) {
            mediaTab = 2
            if (!sdLoading && downloadingUri == null) {
                sdLoading = true
                sdResult = onScanCameraSd()
                sdSelectedUris = emptySet()
                sdLoading = false
            }
        }
    }

    // Bereinige gelöschte IDs aus Auswahl
    LaunchedEffect(photos) {
        val validIds = photos.map { it.id }.toSet()
        multiSelectedIds = multiSelectedIds.intersect(validIds)
    }

    // Zurück-Button beendet zuerst Videoplayer / Mehrfachauswahl, danach die Galerie
    BackHandler(enabled = true) {
        when {
            playingVideo != null -> playingVideo = null
            selectionMode -> multiSelectedIds = emptySet()
            else -> onClose()
        }
    }

    fun toggleSelect(photoId: String) {
        multiSelectedIds = if (photoId in multiSelectedIds) {
            multiSelectedIds - photoId
        } else {
            multiSelectedIds + photoId
        }
    }

    fun startLongPressSelect(photoId: String) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        multiSelectedIds = multiSelectedIds + photoId
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .displayCutoutPadding(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header: Wechselt animiert zwischen Normalmodus & Mehrfachauswahl-Leiste
                AnimatedContent(targetState = selectionMode, label = "galleryHeader") { inSelect ->
                    if (inSelect) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IconButton(
                                onClick = { multiSelectedIds = emptySet() },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Auswahl aufheben",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            Text(
                                text = "${multiSelectedIds.size} ausgewählt",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            OutlinedButton(
                                onClick = {
                                    multiSelectedIds = if (multiSelectedIds.size == photos.size) {
                                        emptySet()
                                    } else {
                                        photos.map { it.id }.toSet()
                                    }
                                },
                                modifier = Modifier.heightIn(min = 40.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                            ) {
                                Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (multiSelectedIds.size == photos.size) "Keine" else "Alle",
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when (mediaTab) {
                                        0 -> when (photos.size) {
                                            0 -> "Galerie"
                                            1 -> "Galerie (1 Foto)"
                                            else -> "Galerie (${photos.size} Fotos)"
                                        }
                                        1 -> when (videos.size) {
                                            0 -> "Videos"
                                            1 -> "Videos (1 Clip)"
                                            else -> "Videos (${videos.size} Clips)"
                                        }
                                        else -> "Kamera-SD (Transfer)"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = when (mediaTab) {
                                        0 -> "Lange drücken für Mehrfachauswahl"
                                        1 -> "30-fps MP4-Clips (720p / 1080p / HQ) & SD-Importe"
                                        else -> "Original-Videos & Fotos direkt von der Sony SD-Karte"
                                    },
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (mediaTab == 0 && photos.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = { multiSelectedIds = setOf(photos.first().id) },
                                    modifier = Modifier.heightIn(min = 42.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                ) {
                                    Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Auswahl", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                }
                            }
                            OutlinedButton(
                                onClick = onClose,
                                modifier = Modifier.heightIn(min = 42.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Fertig", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                // Fotos / Videos / Kamera-SD Umschalter
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val sdCount = sdResult?.items?.size ?: 0
                    val sdLabel = if (sdCount > 0) "Kamera-SD ($sdCount)" else "Kamera-SD"
                    listOf("Fotos (${photos.size})", "Videos (${videos.size})", sdLabel).forEachIndexed { idx, label ->
                        val active = mediaTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .clickable {
                                    mediaTab = idx
                                    if (idx != 0) multiSelectedIds = emptySet()
                                    if (idx == 2 && sdResult == null && !sdLoading) {
                                        scope.launch {
                                            sdLoading = true
                                            sdResult = onScanCameraSd()
                                            sdLoading = false
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (mediaTab == 2) {
                    fun startSerialTransfer(itemsToTransfer: List<CameraSdMediaItem>) {
                        if (itemsToTransfer.isEmpty() || transferJob?.isActive == true) return
                        transferJob = scope.launch {
                            queueTotal = itemsToTransfer.size
                            queueIndex = 0
                            try {
                                itemsToTransfer.forEachIndexed { i, item ->
                                    queueIndex = i + 1
                                    downloadingUri = item.uri
                                    downloadProgress = 0
                                    val ok = onDownloadCameraSdItem(item, sdAutoSaveGallery) { pct ->
                                        downloadProgress = pct
                                    }
                                    if (ok) {
                                        sdCompletedUris = sdCompletedUris + item.uri
                                        sdSelectedUris = sdSelectedUris - item.uri
                                    }
                                }
                            } finally {
                                downloadingUri = null
                                queueIndex = 0
                                queueTotal = 0
                                transferJob = null
                            }
                        }
                    }

                    val rawItems = sdResult?.items.orEmpty()
                    val itemsList = when (sdFilter) {
                        1 -> rawItems.filter { it.kind != "movie" }
                        2 -> rawItems.filter { it.kind == "movie" }
                        else -> rawItems
                    }

                    // Quellen-Banner (USB-MTP oder WLAN „An Smartphone senden“)
                    val sourceLabel = sdResult?.sourceLabel.orEmpty()
                    if (sourceLabel.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.SdStorage,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = sourceLabel,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Steuerleiste: SD auslesen + Auto-Galerie + Gitter/Liste
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                if (!sdLoading) {
                                    scope.launch {
                                        sdLoading = true
                                        sdResult = onScanCameraSd()
                                        sdSelectedUris = emptySet()
                                        sdLoading = false
                                    }
                                }
                            },
                            shape = RoundedCornerShape(11.dp),
                            enabled = !sdLoading && downloadingUri == null,
                            modifier = Modifier.heightIn(min = 42.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (sdLoading) "Lese SD…" else "SD auslesen", fontSize = 12.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { sdAutoSaveGallery = !sdAutoSaveGallery },
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(
                                text = if (sdAutoSaveGallery) "Auto-Galerie: AN" else "Auto-Galerie: AUS",
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { sdGridMode = !sdGridMode },
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier.heightIn(min = 42.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Icon(
                                imageVector = if (sdGridMode) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = if (sdGridMode) "Listenansicht" else "Gitteransicht",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    // Filter-Leiste: Alle | Fotos | Videos + Alle wählen
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        listOf("Alle", "Fotos", "Videos").forEachIndexed { idx, label ->
                            val selected = sdFilter == idx
                            OutlinedButton(
                                onClick = { sdFilter = idx },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 36.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                    contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                ),
                                contentPadding = PaddingValues(horizontal = 6.dp),
                            ) {
                                Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (itemsList.isNotEmpty() && downloadingUri == null) {
                            val allSelected = itemsList.all { it.uri in sdSelectedUris }
                            OutlinedButton(
                                onClick = {
                                    sdSelectedUris = if (allSelected) {
                                        sdSelectedUris - itemsList.map { it.uri }.toSet()
                                    } else {
                                        sdSelectedUris + itemsList.map { it.uri }
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.heightIn(min = 36.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp),
                            ) {
                                Icon(Icons.Rounded.SelectAll, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text(if (allSelected) "Keine" else "Alle", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }

                    // Aktive serielle Warteschlange (1 Datei nach der anderen -> 0 App-Überlastung)
                    if (downloadingUri != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "HQ-Transfer ($queueIndex/$queueTotal) · $downloadProgress%",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    LinearProgressIndicator(
                                        progress = { (downloadProgress / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    )
                                }
                                OutlinedButton(
                                    onClick = { transferJob?.cancel() },
                                    shape = RoundedCornerShape(9.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier.heightIn(min = 34.dp),
                                ) {
                                    Text("Stopp", fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    if (sdSelectedUris.isNotEmpty() && downloadingUri == null) {
                        val selectedItems = itemsList.filter { it.uri in sdSelectedUris }
                        if (selectedItems.isNotEmpty()) {
                            Button(
                                onClick = { startSerialTransfer(selectedItems) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${selectedItems.size} Original-Dateien übertragen",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }

                    if (sdLoading) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = "Lese Sony SD-Karte (USB-MTP / WLAN)…",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else if (itemsList.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.SdStorage,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                        Text(
                                            text = "Komplette ILCE-6600 SD-Galerie",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                        )
                                    }
                                    Text(
                                        text = sdResult?.message
                                            ?: "Greife direkt auf alle Fotos (JPG / Sony RAW .ARW) und Videos (4K / 60fps MP4) auf deiner Sony SD-Karte zu:\n\n• Per USB-Kabel (am schnellsten): An der Kamera Menü → Einrichtung → USB-Verbindung → „MTP“ wählen – AlphaView öffnet die SD-Karte automatisch!\n• Per WLAN (wie Imaging Edge): An der Kamera „An Smartphone senden“ → „Auf Smartphone auswählen“ starten und oben auf „SD auslesen“ tippen.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else if (sdGridMode) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 104.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            items(itemsList, key = { it.uri }) { sdItem ->
                                val isBusy = downloadingUri == sdItem.uri
                                val isChecked = sdItem.uri in sdSelectedUris
                                val isDone = sdItem.uri in sdCompletedUris
                                val isRaw = sdItem.fileExt.equals("ARW", ignoreCase = true) ||
                                    sdItem.fileExt.equals("DNG", ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(11.dp))
                                        .border(
                                            width = if (isChecked) 2.5.dp else 1.dp,
                                            color = if (isChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = RoundedCornerShape(11.dp),
                                        )
                                        .combinedClickable(
                                            enabled = downloadingUri == null,
                                            onClick = {
                                                sdSelectedUris = if (isChecked) {
                                                    sdSelectedUris - sdItem.uri
                                                } else {
                                                    sdSelectedUris + sdItem.uri
                                                }
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                startSerialTransfer(listOf(sdItem))
                                            },
                                        ),
                                ) {
                                    CameraSdThumbImage(
                                        item = sdItem,
                                        onLoadThumbnail = onLoadCameraSdThumbnail,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    // Typ-Badge unten links (VIDEO / RAW / JPG)
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(5.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(
                                                when {
                                                    sdItem.kind == "movie" -> SignalRecRed.copy(alpha = 0.88f)
                                                    isRaw -> Color(0xFF2855B8).copy(alpha = 0.9f)
                                                    else -> Color.Black.copy(alpha = 0.62f)
                                                }
                                            )
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = when {
                                                sdItem.kind == "movie" -> "VIDEO"
                                                isRaw -> "RAW"
                                                else -> sdItem.fileExt.take(4)
                                            },
                                            color = Color.White,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    // Auswahl- / Fertig-Kreis oben rechts
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(5.dp)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    isChecked -> MaterialTheme.colorScheme.primary
                                                    isDone -> Color(0xFF1B7A43)
                                                    else -> Color.Black.copy(alpha = 0.42f)
                                                }
                                            )
                                            .border(1.5.dp, Color.White, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isChecked || isDone) {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                    if (isBusy) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.62f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = "$downloadProgress%",
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            items(itemsList, key = { it.uri }) { sdItem ->
                                val isBusy = downloadingUri == sdItem.uri
                                val isChecked = sdItem.uri in sdSelectedUris
                                val isDone = sdItem.uri in sdCompletedUris
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isChecked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(
                                            width = if (isChecked) 2.dp else 1.dp,
                                            color = if (isChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                        .clickable(enabled = downloadingUri == null) {
                                            sdSelectedUris = if (isChecked) sdSelectedUris - sdItem.uri else sdSelectedUris + sdItem.uri
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 62.dp, height = 46.dp)
                                                .clip(RoundedCornerShape(8.dp)),
                                        ) {
                                            CameraSdThumbImage(
                                                item = sdItem,
                                                onLoadThumbnail = onLoadCameraSdThumbnail,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            if (isChecked) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.CheckCircle,
                                                        contentDescription = null,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(22.dp),
                                                    )
                                                }
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = sdItem.title,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val meta = buildString {
                                                append(if (sdItem.kind == "movie") "Video" else "Foto")
                                                append(" · ")
                                                append(sdItem.resolutionHint.ifBlank { sdItem.fileExt })
                                                if (sdItem.createdTime.isNotBlank()) append(" · ${sdItem.createdTime}")
                                            }
                                            Text(
                                                text = meta,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Button(
                                            onClick = { startSerialTransfer(listOf(sdItem)) },
                                            enabled = downloadingUri == null,
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.heightIn(min = 38.dp),
                                            contentPadding = PaddingValues(horizontal = 10.dp),
                                        ) {
                                            Text(
                                                text = when {
                                                    isBusy -> "$downloadProgress%"
                                                    isDone -> "Fertig"
                                                    else -> "Laden"
                                                },
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    return@Column
                }

                if (mediaTab == 1) {
                    if (videos.isEmpty()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(20.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Videocam,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(32.dp),
                                )
                                Text(
                                    text = "Noch keine Video-Clips vorhanden.",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                )
                                Text(
                                    text = "Bei einer Videoaufnahme speichert AlphaView automatisch einen flüssigen 30-fps-Clip (720p / 1080p / 1080p HQ, wählbar in den Einstellungen). Originale in voller Kamera-FPS findest du auch unter „Kamera-SD“.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            items(videos, key = { it.id }) { clip ->
                                val mins = clip.durationSec / 60
                                val secs = clip.durationSec % 60
                                val durText = "%02d:%02d".format(mins, secs)
                                val sizeMb = clip.sizeBytes / (1024f * 1024f)
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(16f / 9f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(0xFF101412))
                                                .clickable { playingVideo = clip },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (clip.thumbFile.exists()) {
                                                CachedPhotoImage(
                                                    file = clip.thumbFile,
                                                    contentDescription = clip.filename,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(52.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.62f))
                                                    .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    Icons.Rounded.PlayArrow,
                                                    contentDescription = "Video abspielen",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(30.dp),
                                                )
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(8.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(Color.Black.copy(alpha = 0.72f))
                                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(clip.qualityLabel, color = Color(0xFF8BE2A8), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                Text("$durText · ${"%.1f".format(sizeMb)} MB", style = TelemetryTextStyle, color = Color.White, fontSize = 10.sp)
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Button(
                                                onClick = { onSaveVideo(clip) },
                                                shape = RoundedCornerShape(11.dp),
                                                modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp),
                                            ) {
                                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text(
                                                    if (clip.savedToMediaStore) "Gespeichert" else "Speichern",
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = { onShareVideo(clip) },
                                                shape = RoundedCornerShape(11.dp),
                                                modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp),
                                            ) {
                                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text("Teilen", fontSize = 12.sp, maxLines = 1, softWrap = false)
                                            }
                                            OutlinedButton(
                                                onClick = { onDeleteVideo(clip.id) },
                                                shape = RoundedCornerShape(11.dp),
                                                modifier = Modifier.heightIn(min = 42.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp),
                                            ) {
                                                Icon(Icons.Rounded.Delete, contentDescription = "Video löschen", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    return@Column
                }

                // Segmented View Switcher (Fotos)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    GalleryViewMode.entries.forEach { mode ->
                        val active = mode == viewMode
                        val bg by animateColorAsState(
                            if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                            tween(150),
                            label = "tabBg",
                        )
                        val fg by animateColorAsState(
                            if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                            tween(150),
                            label = "tabFg",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(bg)
                                .combinedClickable(
                                    onClick = { onChangeViewMode(mode) },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = fg,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                if (photos.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Noch keine Fotos im Cache. Löse per „Foto“ oder direkt an der ILCE-6600 aus.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    return@Column
                }

                val bottomPad = if (selectionMode) 82.dp else 4.dp

                when (viewMode) {
                    GalleryViewMode.GRID -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 156.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = bottomPad),
                            modifier = Modifier.weight(1f),
                        ) {
                            items(photos, key = { it.id }) { photo ->
                                val isSelected = photo.id in multiSelectedIds
                                val scale by animateFloatAsState(
                                    if (isSelected) 0.96f else 1f,
                                    spring(dampingRatio = 0.78f, stiffness = 500f),
                                    label = "tileScale",
                                )
                                val borderCol by animateColorAsState(
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    tween(140),
                                    label = "tileBorder",
                                )
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .scale(scale)
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = borderCol,
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (selectionMode) {
                                                    toggleSelect(photo.id)
                                                } else {
                                                    selectedId = photo.id
                                                    onChangeViewMode(GalleryViewMode.SINGLE)
                                                }
                                            },
                                            onLongClick = { startLongPressSelect(photo.id) },
                                        ),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1.5f)
                                                .clip(RoundedCornerShape(10.dp)),
                                        ) {
                                            CachedPhotoImage(
                                                file = photo.thumbFile,
                                                contentDescription = photo.filename,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            if (selectionMode || photo.savedToMediaStore) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(6.dp)
                                                        .size(26.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            when {
                                                                isSelected -> MaterialTheme.colorScheme.primary
                                                                selectionMode -> Color.Black.copy(alpha = 0.45f)
                                                                else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)
                                                            }
                                                        )
                                                        .border(1.5.dp, Color.White, CircleShape),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    if (isSelected || (!selectionMode && photo.savedToMediaStore)) {
                                                        Icon(
                                                            Icons.Rounded.Check,
                                                            contentDescription = null,
                                                            tint = Color.White,
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        Text(
                                            text = photo.filename,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${photo.shutterSpeed} · F${photo.fNumber} · ISO ${photo.iso}",
                                            style = TelemetryTextStyle,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (!selectionMode) {
                                            Button(
                                                onClick = { onSaveHq(photo) },
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                            ) {
                                                Icon(
                                                    if (photo.savedToMediaStore) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                                Spacer(Modifier.width(5.dp))
                                                Text(
                                                    if (photo.savedToMediaStore) "Gespeichert" else "HQ speichern",
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    GalleryViewMode.PREVIEW -> {
                        if (activePhoto != null) {
                            Surface(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = Color.Black,
                            ) {
                                CachedPhotoImage(
                                    file = activePhoto.previewFile,
                                    contentDescription = activePhoto.filename,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Text(
                                text = "${activePhoto.filename} · ${activePhoto.shutterSpeed} · F${activePhoto.fNumber} · ISO ${activePhoto.iso} · ${activePhoto.width}×${activePhoto.height}",
                                style = TelemetryTextStyle,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onSaveHq(activePhoto) },
                                    modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (activePhoto.savedToMediaStore) "Erneut speichern" else "HQ speichern", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { onShareMultiple(listOf(activePhoto)) },
                                    modifier = Modifier.heightIn(min = 46.dp),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = "Teilen", modifier = Modifier.size(16.dp))
                                }
                                OutlinedButton(
                                    onClick = { onDeletePhoto(activePhoto.id) },
                                    modifier = Modifier.heightIn(min = 46.dp),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Löschen", modifier = Modifier.size(16.dp))
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(photos, key = { it.id }) { p ->
                                    val active = p.id == activePhoto.id
                                    Box(
                                        modifier = Modifier
                                            .width(86.dp)
                                            .height(58.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(
                                                if (active) 2.5.dp else 1.dp,
                                                if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                RoundedCornerShape(10.dp),
                                            )
                                            .combinedClickable(
                                                onClick = { selectedId = p.id },
                                                onLongClick = { startLongPressSelect(p.id) },
                                            ),
                                    ) {
                                        CachedPhotoImage(
                                            file = p.thumbFile,
                                            contentDescription = p.filename,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    GalleryViewMode.SINGLE -> {
                        if (activePhoto != null) {
                            Surface(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = Color.Black,
                            ) {
                                CachedPhotoImage(
                                    file = activePhoto.previewFile,
                                    contentDescription = activePhoto.filename,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Text(
                                text = "${activePhoto.filename} · ${activePhoto.shutterSpeed} · F${activePhoto.fNumber} · ISO ${activePhoto.iso}",
                                style = TelemetryTextStyle,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onSaveHq(activePhoto) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (activePhoto.savedToMediaStore) "Gespeichert" else "HQ speichern", maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { onShareMultiple(listOf(activePhoto)) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = "Teilen", modifier = Modifier.size(18.dp))
                                }
                                OutlinedButton(
                                    onClick = { onDeletePhoto(activePhoto.id) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Löschen", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    GalleryViewMode.LIST -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = bottomPad),
                            modifier = Modifier.weight(1f),
                        ) {
                            items(photos, key = { it.id }) { photo ->
                                val isSelected = photo.id in multiSelectedIds
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(
                                            width = if (isSelected) 2.dp else 1.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (selectionMode) {
                                                    toggleSelect(photo.id)
                                                } else {
                                                    selectedId = photo.id
                                                    onChangeViewMode(GalleryViewMode.SINGLE)
                                                }
                                            },
                                            onLongClick = { startLongPressSelect(photo.id) },
                                        ),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(modifier = Modifier.size(58.dp).clip(RoundedCornerShape(10.dp))) {
                                            CachedPhotoImage(
                                                file = photo.thumbFile,
                                                contentDescription = photo.filename,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            if (isSelected) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White)
                                                }
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                photo.filename,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                "${photo.shutterSpeed} · F${photo.fNumber} · ISO ${photo.iso} · ${photo.width}×${photo.height}",
                                                style = TelemetryTextStyle,
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (!selectionMode) {
                                            Button(
                                                onClick = { onSaveHq(photo) },
                                                modifier = Modifier.heightIn(min = 42.dp),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp),
                                            ) {
                                                Text(if (photo.savedToMediaStore) "OK" else "HQ", fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Schwebende Mehrfachauswahl-Aktionsleiste unten (Speichern / Teilen / Löschen)
            AnimatedVisibility(
                visible = selectionMode,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(14.dp),
            ) {
                val chosenPhotos = photos.filter { it.id in multiSelectedIds }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                onSaveMultipleHq(chosenPhotos)
                                multiSelectedIds = emptySet()
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${chosenPhotos.size} HQ speichern",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onShareMultiple(chosenPhotos)
                                multiSelectedIds = emptySet()
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Teilen", modifier = Modifier.size(18.dp))
                        }
                        OutlinedButton(
                            onClick = {
                                onDeleteMultiple(multiSelectedIds)
                                multiSelectedIds = emptySet()
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalRecRed),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Löschen", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Inline 720p MP4-Videoplayer (Social-Media-Vorschau abspielen, speichern, teilen)
            playingVideo?.let { clip ->
                val mins = clip.durationSec / 60
                val secs = clip.durationSec % 60
                val durText = "%02d:%02d".format(mins, secs)
                val sizeMb = clip.sizeBytes / (1024f * 1024f)
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color(0xFF0A0D0C),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = clip.filename,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "720p Social-Media-Clip · $durText · ${"%.1f".format(sizeMb)} MB",
                                    style = TelemetryTextStyle,
                                    color = Color(0xFF8BE2A8),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                )
                            }
                            IconButton(onClick = { playingVideo = null }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Player schließen", tint = Color.White)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.Black),
                            contentAlignment = Alignment.Center,
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        val controller = MediaController(ctx)
                                        controller.setAnchorView(this)
                                        setMediaController(controller)
                                        setVideoPath(clip.mp4File.absolutePath)
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = true
                                            start()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { onSaveVideo(clip) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (clip.savedToMediaStore) "Gespeichert" else "In Filme speichern", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { onShareVideo(clip) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp),
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = "Teilen", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
