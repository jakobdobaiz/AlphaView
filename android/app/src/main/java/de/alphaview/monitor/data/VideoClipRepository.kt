package de.alphaview.monitor.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import androidx.core.content.FileProvider
import de.alphaview.monitor.model.CachedVideoClip
import de.alphaview.monitor.model.VideoProxyQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * Hardware-beschleunigter Multi-Qualitäts-Video-Recorder (720p / 1080p / 1080p HQ · konstante 30 FPS)
 * sowie Speicher für direkt von der Sony SD-Karte (avContent) geladene Original-/Proxy-MP4s:
 * - Entkoppelt den LiveView-Decoder vollständig vom H.264-Encoder (O(1) Frame-Referenz, 0 FPS-Verlust im Livebild).
 * - Ein dedizierter 30-FPS-Taktgeber speist den Hardware-Encoder mit gleichmäßigen 33ms-Intervallen,
 *   sodass keine ruckelnden 15-FPS-Sprünge entstehen.
 * - Unterstützt zusätzlich den direkten Import echter Kamera-MP4-Dateien von der SD-Karte.
 */
class VideoClipRepository(
    private val context: Context,
    private val maxClips: Int = 60,
) {
    private val clipsDir = File(context.cacheDir, "alphaview_videos").apply { mkdirs() }
    private val _clips = MutableStateFlow<List<CachedVideoClip>>(emptyList())
    val clips: StateFlow<List<CachedVideoClip>> = _clips.asStateFlow()

    private val encoderScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private val latestFrameRef = AtomicReference<Bitmap?>(null)
    private var pacerJob: Job? = null

    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var trackIndex: Int = -1
    private var muxerStarted: Boolean = false
    @Volatile
    private var activeRecording: Boolean = false
    private var currentQuality: VideoProxyQuality = VideoProxyQuality.FHD_1080P
    private var currentId: String = ""
    private var currentFilename: String = ""
    private var currentMp4File: File? = null
    private var currentThumbFile: File? = null
    private var startTimeMs: Long = 0L
    private var encodedFrameCount: Int = 0
    private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    fun startProxyRecording(quality: VideoProxyQuality = VideoProxyQuality.FHD_1080P): Boolean {
        val started = synchronized(lock) {
            if (activeRecording) return true
            val id = UUID.randomUUID().toString()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())
            val tag = quality.shortLabel.replace(" ", "_")
            val filename = "AlphaView_${tag}_$stamp.mp4"
            val mp4File = File(clipsDir, "${id}.mp4")
            val thumbFile = File(clipsDir, "${id}_thumb.jpg")

            runCatching {
                val format = MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_AVC,
                    quality.width,
                    quality.height,
                ).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, quality.bitrateBps)
                    setInteger(MediaFormat.KEY_FRAME_RATE, quality.fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                }
                val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val surface = codec.createInputSurface()
                codec.start()

                val mediaMuxer = MediaMuxer(mp4File.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

                encoder = codec
                inputSurface = surface
                muxer = mediaMuxer
                trackIndex = -1
                muxerStarted = false
                currentQuality = quality
                currentId = id
                currentFilename = filename
                currentMp4File = mp4File
                currentThumbFile = thumbFile
                startTimeMs = System.currentTimeMillis()
                encodedFrameCount = 0
                activeRecording = true
                true
            }.getOrElse {
                releaseRecorderLocked()
                runCatching { mp4File.delete() }
                false
            }
        }

        if (started) {
            startFramePacer(quality)
        }
        return started
    }

    /**
     * Nicht-blockierend: legt das aktuellste LiveView-Bitmap nur in eine AtomicReference.
     * Dadurch bremst die Video-Codierung den LiveView-Stream der ILCE-6600 zu 0 % aus!
     */
    fun submitLiveViewFrame(bitmap: Bitmap) {
        if (!activeRecording || bitmap.isRecycled) return
        latestFrameRef.set(bitmap)
    }

    private fun startFramePacer(quality: VideoProxyQuality) {
        pacerJob?.cancel()
        val intervalMs = (1000L / quality.fps.coerceAtLeast(24)).coerceAtLeast(20L)
        pacerJob = encoderScope.launch {
            var nextTickMs = System.currentTimeMillis()
            while (isActive && activeRecording) {
                val bmp = latestFrameRef.get()
                if (bmp != null && !bmp.isRecycled) {
                    encodeSingleFrame(bmp, quality.width, quality.height)
                }
                nextTickMs += intervalMs
                val waitMs = (nextTickMs - System.currentTimeMillis()).coerceIn(4L, intervalMs)
                if (System.currentTimeMillis() - nextTickMs > intervalMs * 4L) {
                    nextTickMs = System.currentTimeMillis()
                }
                delay(waitMs)
            }
        }
    }

    private fun encodeSingleFrame(bitmap: Bitmap, targetW: Int, targetH: Int) {
        synchronized(lock) {
            if (!activeRecording) return
            val surface = inputSurface ?: return
            if (bitmap.isRecycled) return

            if (encodedFrameCount == 0) {
                currentThumbFile?.let { tf ->
                    runCatching {
                        val tw = 480
                        val th = (tw * bitmap.height / bitmap.width.coerceAtLeast(1)).coerceAtLeast(270)
                        val thumb = Bitmap.createScaledBitmap(bitmap, tw, th, true)
                        FileOutputStream(tf).use { out -> thumb.compress(Bitmap.CompressFormat.JPEG, 82, out) }
                        if (thumb !== bitmap) thumb.recycle()
                    }
                }
            }

            runCatching {
                val canvas = surface.lockCanvas(null)
                try {
                    canvas.drawColor(Color.BLACK)
                    val srcRatio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
                    val dstRatio = targetW.toFloat() / targetH.toFloat()
                    val drawW: Int
                    val drawH: Int
                    if (srcRatio > dstRatio) {
                        drawW = targetW
                        drawH = (targetW / srcRatio).toInt()
                    } else {
                        drawH = targetH
                        drawW = (targetH * srcRatio).toInt()
                    }
                    val left = (targetW - drawW) / 2
                    val top = (targetH - drawH) / 2
                    canvas.drawBitmap(bitmap, null, Rect(left, top, left + drawW, top + drawH), drawPaint)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                encodedFrameCount++
                drainEncoderLocked(endOfStream = false)
            }
        }
    }

    suspend fun stopAndSaveProxyRecording(): CachedVideoClip? = withContext(Dispatchers.IO) {
        activeRecording = false
        val job = pacerJob
        pacerJob = null
        job?.cancel()
        runCatching { job?.join() }
        latestFrameRef.set(null)

        synchronized(lock) {
            val mp4File = currentMp4File ?: return@withContext null
            val thumbFile = currentThumbFile ?: return@withContext null
            val id = currentId
            val filename = currentFilename
            val frames = encodedFrameCount
            val quality = currentQuality
            val durationSec = (((System.currentTimeMillis() - startTimeMs) / 1000L).toInt()).coerceAtLeast(1)

            runCatching {
                encoder?.signalEndOfInputStream()
                drainEncoderLocked(endOfStream = true)
            }
            releaseRecorderLocked()
            currentMp4File = null
            currentThumbFile = null

            if (frames < 4 || !mp4File.exists() || mp4File.length() < 2048L) {
                runCatching { mp4File.delete() }
                runCatching { thumbFile.delete() }
                return@withContext null
            }

            val clip = CachedVideoClip(
                id = id,
                filename = filename,
                timestampMs = System.currentTimeMillis(),
                mp4File = mp4File,
                thumbFile = thumbFile,
                durationSec = durationSec,
                sizeBytes = mp4File.length(),
                width = quality.width,
                height = quality.height,
                fps = quality.fps,
                qualityLabel = "${quality.shortLabel} · ${quality.fps} fps",
                savedToMediaStore = false,
            )

            appendClipLocked(clip)
            clip
        }
    }

    /**
     * Importiert eine direkt von der Sony ILCE-6600 SD-Karte (avContent) geladene MP4-Datei
     * in voller nativer Kamera-Auflösung und nativer Bildrate (z. B. 1080p/4K · 25/50/60 fps).
     */
    suspend fun ingestExternalCameraVideo(
        videoBytes: ByteArray,
        originalFilename: String,
    ): CachedVideoClip? = withContext(Dispatchers.IO) {
        if (videoBytes.size < 4096) return@withContext null
        val id = UUID.randomUUID().toString()
        val safeName = originalFilename.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "Sony_SD_$id.mp4" }
        val mp4File = File(clipsDir, "${id}.mp4")
        val thumbFile = File(clipsDir, "${id}_thumb.jpg")

        runCatching {
            mp4File.writeBytes(videoBytes)
            var width = 1920
            var height = 1080
            var durationSec = 1
            var fps = 30

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(mp4File.absolutePath)
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: width
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: height
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 1000L
                durationSec = (durMs / 1000L).toInt().coerceAtLeast(1)
                val frameCount = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                if (frameCount != null && durMs > 0L) {
                    fps = ((frameCount * 1000L) / durMs).toInt().coerceIn(24, 120)
                }
                val frameBmp = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (frameBmp != null) {
                    val tw = 480
                    val th = (tw * frameBmp.height / frameBmp.width.coerceAtLeast(1)).coerceAtLeast(270)
                    val scaled = Bitmap.createScaledBitmap(frameBmp, tw, th, true)
                    FileOutputStream(thumbFile).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 82, out) }
                    if (scaled !== frameBmp) scaled.recycle()
                    frameBmp.recycle()
                }
            } finally {
                runCatching { retriever.release() }
            }

            val resTag = when {
                height >= 2000 -> "4K"
                height >= 1000 -> "1080p"
                else -> "${height}p"
            }
            val clip = CachedVideoClip(
                id = id,
                filename = if (safeName.endsWith(".mp4", true)) safeName else "$safeName.mp4",
                timestampMs = System.currentTimeMillis(),
                mp4File = mp4File,
                thumbFile = thumbFile,
                durationSec = durationSec,
                sizeBytes = mp4File.length(),
                width = width,
                height = height,
                fps = fps,
                qualityLabel = "Kamera-SD $resTag · ${fps} fps",
                savedToMediaStore = false,
            )
            synchronized(lock) { appendClipLocked(clip) }
            clip
        }.getOrElse {
            runCatching { mp4File.delete() }
            runCatching { thumbFile.delete() }
            null
        }
    }

    private fun appendClipLocked(clip: CachedVideoClip) {
        val next = listOf(clip) + _clips.value
        val evicted = next.drop(maxClips)
        evicted.forEach { old ->
            runCatching { old.mp4File.delete() }
            runCatching { old.thumbFile.delete() }
        }
        _clips.value = next.take(maxClips)
    }

    private fun drainEncoderLocked(endOfStream: Boolean) {
        val codec = encoder ?: return
        val mediaMuxer = muxer ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        val timeoutUs = if (endOfStream) 10_000L else 0L
        var eosLoops = 0

        while (true) {
            val outIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++eosLoops > 18) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = mediaMuxer.addTrack(codec.outputFormat)
                        mediaMuxer.start()
                        muxerStarted = true
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outIndex)
                    if (encodedData != null && bufferInfo.size > 0 && muxerStarted &&
                        (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                    ) {
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        mediaMuxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
                else -> break
            }
        }
    }

    private fun releaseRecorderLocked() {
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        encoder = null
        runCatching { inputSurface?.release() }
        inputSurface = null
        runCatching {
            if (muxerStarted) muxer?.stop()
        }
        runCatching { muxer?.release() }
        muxer = null
        muxerStarted = false
        trackIndex = -1
    }

    suspend fun saveClipToMediaStore(clip: CachedVideoClip): Boolean = withContext(Dispatchers.IO) {
        if (!clip.mp4File.exists()) return@withContext false
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, clip.filename)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AlphaView")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
        val ok = runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                clip.mp4File.inputStream().use { inp -> inp.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        }.getOrDefault(false)

        if (ok) {
            _clips.value = _clips.value.map {
                if (it.id == clip.id) it.copy(savedToMediaStore = true) else it
            }
        }
        ok
    }

    fun buildShareClipIntent(clip: CachedVideoClip): Intent? {
        if (!clip.mp4File.exists()) return null
        val uri: Uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", clip.mp4File)
        }.getOrNull() ?: return null
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun deleteClip(clipId: String) {
        val target = _clips.value.firstOrNull { it.id == clipId }
        if (target != null) {
            runCatching { target.mp4File.delete() }
            runCatching { target.thumbFile.delete() }
        }
        _clips.value = _clips.value.filterNot { it.id == clipId }
    }
}
