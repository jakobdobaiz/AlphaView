package de.alphaview.monitor.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.alphaview.monitor.model.CachedPhoto
import de.alphaview.monitor.model.GalleryViewMode
import de.alphaview.monitor.ui.theme.TelemetryTextStyle
import java.io.File

/**
 * Vollbreiter horizontaler Touch-Drehregler (Wisch-Skala) für Zeit, Blende, ISO & EV.
 * Die gesamte Zeile reagiert auf Links-/Rechts-Wischen unter einer festen Mittelmarkierung.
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
    val currentIndex = candidates.indexOf(currentValue).coerceAtLeast(0)
    var dragAccum by remember(label) { mutableFloatStateOf(0f) }

    val borderColor = MaterialTheme.colorScheme.outline
    val accentColor = MaterialTheme.colorScheme.primary
    val accentSoft = MaterialTheme.colorScheme.primaryContainer
    val surfaceColor = MaterialTheme.colorScheme.surface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .height(56.dp)
            .pointerInput(candidates, currentValue) {
                detectDragGestures(
                    onDragEnd = { dragAccum = 0f },
                    onDragCancel = { dragAccum = 0f },
                ) { change, dragAmount ->
                    change.consume()
                    dragAccum -= dragAmount.x
                    val stepPx = 38f
                    val steps = (dragAccum / stepPx).toInt()
                    if (steps != 0) {
                        dragAccum -= steps * stepPx
                        val nextIdx = (currentIndex + steps).coerceIn(0, candidates.lastIndex)
                        if (nextIdx != currentIndex) {
                            onSelectValue(candidates[nextIdx])
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = surfaceColor)
            val centerX = size.width / 2f
            drawRect(
                color = accentSoft.copy(alpha = 0.72f),
                topLeft = Offset(centerX - 36.dp.toPx(), 0f),
                size = Size(72.dp.toPx(), size.height),
            )
            // Knurled horizontal ruler ticks
            val spacing = 18.dp.toPx()
            val count = (size.width / spacing).toInt() + 2
            for (i in -count / 2..count / 2) {
                val x = centerX + i * spacing
                val major = i % 4 == 0
                drawLine(
                    color = if (i == 0) accentColor else mutedColor.copy(alpha = 0.45f),
                    start = Offset(x, 4f),
                    end = Offset(x, if (major) 20f else 12f),
                    strokeWidth = if (major) 2.5f else 1.5f,
                    cap = StrokeCap.Round,
                )
            }
            // Fixed central dark-sage indicator needle
            drawLine(
                color = accentColor,
                start = Offset(centerX, 0f),
                end = Offset(centerX, 16.dp.toPx()),
                strokeWidth = 4f,
            )
            drawRect(color = borderColor, style = Stroke(width = 2f))
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val prevText = candidates.getOrNull(currentIndex - 1)?.let(formatValue).orEmpty()
            val nextText = candidates.getOrNull(currentIndex + 1)?.let(formatValue).orEmpty()
            Text(prevText, style = TelemetryTextStyle, color = mutedColor)
            Text(
                text = formatValue(currentValue),
                style = TelemetryTextStyle,
                color = accentColor,
                fontWeight = FontWeight.Bold,
            )
            Text(nextText, style = TelemetryTextStyle, color = mutedColor)
        }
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
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text("Vorschau nicht verfügbar", color = Color.White, fontSize = 12.sp)
        }
    }
}

/**
 * Galerie-Ansicht mit 4 umschaltbaren Visualisierungsoptionen:
 * Gitter | Vorschau (mit Filmstreifen) | Einzel (Vollbild) | Liste
 */
@Composable
fun GalleryBrowserSheet(
    photos: List<CachedPhoto>,
    viewMode: GalleryViewMode,
    onChangeViewMode: (GalleryViewMode) -> Unit,
    onSaveHq: (CachedPhoto) -> Unit,
    onDeletePhoto: (String) -> Unit,
    onClose: () -> Unit,
) {
    var selectedId by remember(photos) { mutableStateOf(photos.firstOrNull()?.id) }
    val activePhoto = photos.firstOrNull { it.id == selectedId } ?: photos.firstOrNull()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Galerie (${photos.size}/25)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                OutlinedButton(onClick = onClose, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("Schließen", fontSize = 12.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GalleryViewMode.entries.forEach { mode ->
                    val active = mode == viewMode
                    OutlinedButton(
                        onClick = { onChangeViewMode(mode) },
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            contentColor = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                        ),
                        contentPadding = PaddingValues(horizontal = 6.dp),
                    ) {
                        Text(mode.label, fontSize = 12.sp, maxLines = 1)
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

            when (viewMode) {
                GalleryViewMode.GRID -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 170.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        items(photos, key = { it.id }) { photo ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CachedPhotoImage(
                                        file = photo.thumbFile,
                                        contentDescription = photo.filename,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1.5f)
                                            .clip(RoundedCornerShape(8.dp)),
                                    )
                                    Text(photo.filename, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                    Text(
                                        "${photo.shutterSpeed} · F${photo.fNumber} · ISO ${photo.iso} · ${photo.ev} EV",
                                        style = TelemetryTextStyle,
                                    )
                                    Button(
                                        onClick = { onSaveHq(photo) },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) { Text(if (photo.savedToMediaStore) "Gespeichert" else "HQ speichern") }
                                }
                            }
                        }
                    }
                }
                GalleryViewMode.PREVIEW -> {
                    if (activePhoto != null) {
                        Surface(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onSaveHq(activePhoto) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("HQ speichern")
                            }
                            OutlinedButton(onClick = { onDeletePhoto(activePhoto.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Löschen")
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(photos, key = { it.id }) { p ->
                                OutlinedButton(
                                    onClick = { selectedId = p.id },
                                    modifier = Modifier.width(120.dp).height(54.dp),
                                ) { Text(p.shutterSpeed, style = TelemetryTextStyle) }
                            }
                        }
                    }
                }
                GalleryViewMode.SINGLE -> {
                    if (activePhoto != null) {
                        Surface(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = Color.Black,
                        ) {
                            CachedPhotoImage(
                                file = activePhoto.previewFile,
                                contentDescription = activePhoto.filename,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onSaveHq(activePhoto) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("HQ speichern")
                            }
                            OutlinedButton(onClick = { onDeletePhoto(activePhoto.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Löschen")
                            }
                        }
                    }
                }
                GalleryViewMode.LIST -> {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        items(photos, key = { it.id }) { photo ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CachedPhotoImage(
                                            file = photo.thumbFile,
                                            contentDescription = photo.filename,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)),
                                        )
                                        Column {
                                            Text(photo.filename, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                            Text(
                                                "${photo.shutterSpeed} · F${photo.fNumber} · ISO ${photo.iso} · ${photo.width}×${photo.height}",
                                                style = TelemetryTextStyle,
                                            )
                                        }
                                    }
                                    Button(onClick = { onSaveHq(photo) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                        Text("HQ")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
