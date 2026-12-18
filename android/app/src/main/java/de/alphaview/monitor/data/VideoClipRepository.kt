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
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import androidx.core.content.FileProvider
import de.alphaview.monitor.model.CachedVideoClip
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
 * Hardware-beschleunigter 720p-Social-Media-Proxy-Recorder & Video-Galerie-Speicher:
 * - Zeichnet während einer bestätigten Kamera-Videoaufnahme automatisch eine schlanke
 *   720p H.264 MP4-Vorschau (1280×720, ~3.5 Mbit/s, ~25 MB/Min.) direkt aus dem LiveView-Stream auf.
 * - Null zusätzliche WLAN-Last auf der ILCE-6600, sofort nach Aufnahme-Stopp in der Galerie abspielbar,
 *   per 1-Tap in Movies/AlphaView speicherbar und direkt für Instagram/TikTok/WhatsApp teilbar.
 */
class VideoClipRepository(
    private val context: Context,
    private val maxClips: Int = 60,
) {
    private val clipsDir = File(context.cacheDir, "alphaview_videos").apply { mkdirs() }
    private val _clips = MutableStateFlow<List<CachedVideoClip>>(emptyList())
    val clips: StateFlow<List<CachedVideoClip>> = _clips.asStateFlow()

    private val lock = Any()
    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var trackIndex: Int = -1
    private var muxerStarted: Boolean = false
    private var activeRecording: Boolean = false
    private var currentId: String = ""
    private var currentFilename: String = ""
    private var currentMp4File: File? = null
    private var currentThumbFile: File? = null
    private var startTimeMs: Long = 0L
    private var lastFrameSubmitMs: Long = 0L
    private var encodedFrameCount: Int = 0
    private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    companion object {
        private const val VIDEO_W = 1280
        private const val VIDEO_H = 720
        private const val VIDEO_BITRATE = 3_500_000
        private const val VIDEO_FPS = 25
        private const val MIN_FRAME_INTERVAL_MS = 34L
    }

    fun startProxyRecording(): Boolean = synchronized(lock) {
        if (activeRecording) return true
        val id = UUID.randomUUID().toString()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.GERMANY).format(Date())
        val filename = "AlphaView_720p_$stamp.mp4"
        val mp4File = File(clipsDir, "${id}.mp4")
        val thumbFile = File(clipsDir, "${id}_thumb.jpg")

        val started = runCatching {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_W, VIDEO_H).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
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
            currentId = id
            currentFilename = filename
            currentMp4File = mp4File
            currentThumbFile = thumbFile
            startTimeMs = System.currentTimeMillis()
            lastFrameSubmitMs = 0L
            encodedFrameCount = 0
            activeRecording = true
            true
        }.getOrElse {
            releaseRecorderLocked()
            runCatching { mp4File.delete() }
            false
        }
        started
    }

    fun submitLiveViewFrame(bitmap: Bitmap) {
        synchronized(lock) {
            if (!activeRecording) return
            val now = System.currentTimeMillis()
            if (now - lastFrameSubmitMs < MIN_FRAME_INTERVAL_MS) return
            val surface = inputSurface ?: return
            if (bitmap.isRecycled) return

            // Erstes Frame als Galerie-Thumbnail sichern
            if (encodedFrameCount == 0) {
                currentThumbFile?.let { tf ->
                    runCatching {
                        val thumb = Bitmap.createScaledBitmap(bitmap, 420, (420 * bitmap.height / bitmap.width.coerceAtLeast(1)).coerceAtLeast(240), true)
                        FileOutputStream(tf).use { out -> thumb.compress(Bitmap.CompressFormat.JPEG, 78, out) }
                        if (thumb !== bitmap) thumb.recycle()
                    }
                }
            }

            runCatching {
                val canvas = surface.lockCanvas(null)
                try {
                    canvas.drawColor(Color.BLACK)
                    val srcRatio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()
                    val dstRatio = VIDEO_W.toFloat() / VIDEO_H.toFloat()
                    val drawW: Int
                    val drawH: Int
                    if (srcRatio > dstRatio) {
                        drawW = VIDEO_W
                        drawH = (VIDEO_W / srcRatio).toInt()
                    } else {
                        drawH = VIDEO_H
                        drawW = (VIDEO_H * srcRatio).toInt()
                    }
                    val left = (VIDEO_W - drawW) / 2
                    val top = (VIDEO_H - drawH) / 2
                    canvas.drawBitmap(bitmap, null, Rect(left, top, left + drawW, top + drawH), drawPaint)
                } finally {
                    surface.unlockCanvasAndPost(canvas)
                }
                lastFrameSubmitMs = now
                encodedFrameCount++
                drainEncoderLocked(endOfStream = false)
            }
        }
    }

    suspend fun stopAndSaveProxyRecording(): CachedVideoClip? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (!activeRecording) return@withContext null
            activeRecording = false
            val mp4File = currentMp4File
            val thumbFile = currentThumbFile
            val id = currentId
            val filename = currentFilename
            val frames = encodedFrameCount
            val durationSec = (((System.currentTimeMillis() - startTimeMs) / 1000L).toInt()).coerceAtLeast(1)

            runCatching {
                encoder?.signalEndOfInputStream()
                drainEncoderLocked(endOfStream = true)
            }
            releaseRecorderLocked()

            if (mp4File == null || thumbFile == null || frames < 4 || !mp4File.exists() || mp4File.length() < 2048L) {
                runCatching { mp4File?.delete() }
                runCatching { thumbFile?.delete() }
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
                width = VIDEO_W,
                height = VIDEO_H,
                savedToMediaStore = false,
            )

            val next = (listOf(clip) + _clips.value)
            val evicted = next.drop(maxClips)
            evicted.forEach { old ->
                runCatching { old.mp4File.delete() }
                runCatching { old.thumbFile.delete() }
            }
            _clips.value = next.take(maxClips)
            clip
        }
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
