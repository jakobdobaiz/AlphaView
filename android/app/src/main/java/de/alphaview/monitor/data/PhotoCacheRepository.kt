package de.alphaview.monitor.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import de.alphaview.monitor.model.CachedPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Speicherschonende Galerie-Pipeline für das Google Pixel 7a:
 * - Unangetastete Original-HQ-JPEG-Datei im Zwischenspeicher (bis zu 500 Aufnahmen pro Session;
 *   auf der SD-Karte & nach Export in Bilder/AlphaView unbegrenzt)
 * - Sofortiges ~380px Thumbnail (JPEG 70%) für flüssiges 60-FPS-Scrollen
 * - ~1200px Vorschau für die Vollbild-Lightbox
 * - 1-Tap & Mehrfachauswahl MediaStore-Export nach Pictures/AlphaView + Teilen
 */
class PhotoCacheRepository(
    private val context: Context,
    private val maxRingBufferSize: Int = 500,
) {
    private val cacheDir = File(context.cacheDir, "alphaview_hq").apply { mkdirs() }
    private val _photos = MutableStateFlow<List<CachedPhoto>>(emptyList())
    val photos: StateFlow<List<CachedPhoto>> = _photos.asStateFlow()

    suspend fun ingestOriginalHqJpeg(
        originalBytes: ByteArray,
        shutter: String,
        fNumber: String,
        iso: String,
        ev: String,
    ): CachedPhoto = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())
        val filename = "AlphaView_$stamp.jpg"

        val hqFile = File(cacheDir, "${id}_hq.jpg")
        hqFile.writeBytes(originalBytes)

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(originalBytes, 0, originalBytes.size, boundsOpts)
        val fullW = boundsOpts.outWidth.coerceAtLeast(1)
        val fullH = boundsOpts.outHeight.coerceAtLeast(1)

        val thumbFile = File(cacheDir, "${id}_thumb.jpg")
        val previewFile = File(cacheDir, "${id}_preview.jpg")
        writeScaledJpeg(originalBytes, fullW, targetWidth = 380, quality = 70, output = thumbFile)
        writeScaledJpeg(originalBytes, fullW, targetWidth = 1200, quality = 86, output = previewFile)

        val item = CachedPhoto(
            id = id,
            filename = filename,
            timestampMs = System.currentTimeMillis(),
            thumbFile = thumbFile,
            previewFile = previewFile,
            hqFile = hqFile,
            hqSizeBytes = originalBytes.size.toLong(),
            width = fullW,
            height = fullH,
            shutterSpeed = shutter,
            fNumber = fNumber,
            iso = iso,
            ev = ev,
        )

        val updated = listOf(item) + _photos.value
        val kept = updated.take(maxRingBufferSize)
        val evicted = updated.drop(maxRingBufferSize)
        evicted.forEach { old ->
            old.hqFile.delete()
            old.previewFile.delete()
            old.thumbFile.delete()
        }
        _photos.value = kept
        item
    }

    suspend fun saveOriginalToMediaStore(photo: CachedPhoto): Boolean = withContext(Dispatchers.IO) {
        if (!photo.hqFile.exists()) return@withContext false
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, photo.filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AlphaView")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext false

        return@withContext try {
            resolver.openOutputStream(uri)?.use { out ->
                photo.hqFile.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            _photos.value = _photos.value.map {
                if (it.id == photo.id) it.copy(savedToMediaStore = true) else it
            }
            true
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    suspend fun saveMultipleToMediaStore(selected: List<CachedPhoto>): Int = withContext(Dispatchers.IO) {
        var count = 0
        for (photo in selected) {
            if (saveOriginalToMediaStore(photo)) count++
        }
        count
    }

    suspend fun saveRawFileToDownloads(sourceFile: File, displayName: String): Boolean = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return@withContext false
        val safeName = displayName.ifBlank { "AlphaView_${System.currentTimeMillis()}.ARW" }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
            put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AlphaView")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext false
        return@withContext try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { inp -> inp.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            false
        }
    }

    fun buildShareIntent(photo: CachedPhoto): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            photo.hqFile,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun buildMultiShareIntent(selected: List<CachedPhoto>): Intent? {
        if (selected.isEmpty()) return null
        if (selected.size == 1) return buildShareIntent(selected.first())
        val uris = ArrayList<Uri>(selected.size)
        for (photo in selected) {
            if (photo.hqFile.exists()) {
                uris += FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    photo.hqFile,
                )
            }
        }
        if (uris.isEmpty()) return null
        return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/jpeg"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun deletePhoto(photoId: String) {
        val target = _photos.value.firstOrNull { it.id == photoId } ?: return
        target.hqFile.delete()
        target.previewFile.delete()
        target.thumbFile.delete()
        _photos.value = _photos.value.filterNot { it.id == photoId }
    }

    fun deletePhotos(photoIds: Set<String>) {
        if (photoIds.isEmpty()) return
        val targets = _photos.value.filter { it.id in photoIds }
        targets.forEach { target ->
            target.hqFile.delete()
            target.previewFile.delete()
            target.thumbFile.delete()
        }
        _photos.value = _photos.value.filterNot { it.id in photoIds }
    }

    private fun writeScaledJpeg(
        sourceBytes: ByteArray,
        sourceWidth: Int,
        targetWidth: Int,
        quality: Int,
        output: File,
    ) {
        var sampleSize = 1
        while (sourceWidth / (sampleSize * 2) >= targetWidth) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size, opts) ?: return
        val ratio = targetWidth.toFloat() / decoded.width.coerceAtLeast(1)
        val scaled = if (ratio < 1f) {
            Bitmap.createScaledBitmap(
                decoded,
                targetWidth,
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            decoded
        }
        FileOutputStream(output).use { fos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, fos)
        }
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
    }
}
