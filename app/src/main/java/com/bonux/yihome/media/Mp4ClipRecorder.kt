package com.bonux.yihome.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import com.bonux.yihome.R
import com.bonux.yihome.p2p.AvFrame
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Mp4ClipRecorder(
    private val context: Context,
    private val cameraName: String,
    private val onLog: (String) -> Unit = {}
) {
    private val lock = Any()
    private var active = false
    private var muxer: MediaMuxer? = null
    private var tempFile: File? = null
    private var videoTrackIndex = -1
    private var muxerStarted = false
    private var startMonoUs = 0L
    private var lastPtsUs = -1L
    private var frameCount = 0

    val isRecording: Boolean
        get() = synchronized(lock) { active }

    fun start() {
        synchronized(lock) {
            if (active) return
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(context.cacheDir, "yiclean_rec_$ts.mp4")
            tempFile = outFile
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            videoTrackIndex = -1
            muxerStarted = false
            startMonoUs = 0L
            lastPtsUs = -1L
            frameCount = 0
            active = true
            onLog("MP4 recording armed -> ${outFile.name}")
        }
    }

    fun writeVideoFrame(frame: AvFrame) {
        synchronized(lock) {
            if (!active || frame.data.isEmpty()) return
            val activeMuxer = muxer ?: return

            if (!muxerStarted) {
                if (!frame.isIFrame) return
                val w = if (frame.videoWidth > 0) frame.videoWidth else 1920
                val h = if (frame.videoHeight > 0) frame.videoHeight else 1080
                val format = buildVideoFormat(frame.data, w, h, frame.isH265) ?: return
                try {
                    videoTrackIndex = activeMuxer.addTrack(format)
                    activeMuxer.start()
                    muxerStarted = true
                    startMonoUs = SystemClock.elapsedRealtimeNanos() / 1000L
                    lastPtsUs = -1L
                    onLog("MP4 muxer started (${if (frame.isH265) "HEVC" else "AVC"} ${w}x${h})")
                } catch (e: Exception) {
                    onLog("MP4 muxer start failed: ${e.message}")
                    abortLocked()
                    return
                }
            }

            if (videoTrackIndex < 0) return
            val nowMonoUs = SystemClock.elapsedRealtimeNanos() / 1000L
            val rawPtsUs = (nowMonoUs - startMonoUs).coerceAtLeast(0L)
            val ptsUs = if (rawPtsUs > lastPtsUs) rawPtsUs else lastPtsUs + 33_333L
            lastPtsUs = ptsUs

            val info = MediaCodec.BufferInfo().apply {
                offset = 0
                size = frame.data.size
                presentationTimeUs = ptsUs
                flags = if (frame.isIFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            }
            try {
                activeMuxer.writeSampleData(videoTrackIndex, ByteBuffer.wrap(frame.data), info)
                frameCount++
            } catch (e: Exception) {
                onLog("MP4 write frame error: ${e.message}")
            }
        }
    }

    fun stopAndSave(): Result<String> {
        val fileToSave: File?
        val hadFrames: Boolean
        synchronized(lock) {
            if (!active) return Result.failure(IllegalStateException(context.getString(R.string.media_rec_not_active)))
            active = false
            hadFrames = muxerStarted && frameCount > 0
            val m = muxer
            muxer = null
            if (m != null) {
                if (muxerStarted) {
                    runCatching { m.stop() }
                }
                runCatching { m.release() }
            }
            muxerStarted = false
            videoTrackIndex = -1
            fileToSave = tempFile
            tempFile = null
        }

        if (fileToSave == null || !hadFrames || !fileToSave.exists() || fileToSave.length() < 1024L) {
            fileToSave?.delete()
            return Result.failure(IllegalStateException(context.getString(R.string.media_rec_no_keyframe)))
        }

        return try {
            val safeName = cameraName.replace(Regex("[^A-Za-z0-9_\\-]"), "_").take(24).ifBlank { "YiCam" }
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "YiClean_${safeName}_$ts.mp4"

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/YiClean")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error(context.getString(R.string.media_store_create_failed))

            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(fileToSave).use { input ->
                    input.copyTo(out)
                }
            } ?: error(context.getString(R.string.media_store_stream_failed))

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
            }
            fileToSave.delete()
            Result.success(fileName)
        } catch (e: Exception) {
            fileToSave.delete()
            Result.failure(e)
        }
    }

    private fun abortLocked() {
        active = false
        val m = muxer
        muxer = null
        if (m != null) {
            runCatching { m.release() }
        }
        tempFile?.delete()
        tempFile = null
        muxerStarted = false
        videoTrackIndex = -1
    }

    companion object {
        data class H264Csd(val sps: ByteArray, val pps: ByteArray)

        fun splitAnnexBNals(data: ByteArray): List<ByteArray> {
            val starts = mutableListOf<Int>()
            var i = 0
            while (i + 3 < data.size) {
                if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) {
                    if (data[i + 2].toInt() == 1) {
                        starts.add(i + 3)
                        i += 3
                        continue
                    } else if (i + 3 < data.size && data[i + 2].toInt() == 0 && data[i + 3].toInt() == 1) {
                        starts.add(i + 4)
                        i += 4
                        continue
                    }
                }
                i++
            }
            if (starts.isEmpty()) return emptyList()
            val nals = ArrayList<ByteArray>(starts.size)
            for (idx in starts.indices) {
                val start = starts[idx]
                var end = if (idx + 1 < starts.size) starts[idx + 1] - 3 else data.size
                while (end > start && data[end - 1].toInt() == 0) end--
                if (end > start) {
                    nals.add(data.copyOfRange(start, end))
                }
            }
            return nals
        }

        fun extractH264Csd(keyframeAnnexB: ByteArray): H264Csd? {
            var sps: ByteArray? = null
            var pps: ByteArray? = null
            for (nal in splitAnnexBNals(keyframeAnnexB)) {
                val nalType = nal[0].toInt() and 0x1F
                if (nalType == 7 && sps == null) sps = prependStartCode(nal)
                if (nalType == 8 && pps == null) pps = prependStartCode(nal)
            }
            return if (sps != null && pps != null) H264Csd(sps, pps) else null
        }

        fun extractH265Csd(keyframeAnnexB: ByteArray): ByteArray? {
            var vps: ByteArray? = null
            var sps: ByteArray? = null
            var pps: ByteArray? = null
            for (nal in splitAnnexBNals(keyframeAnnexB)) {
                val nalType = (nal[0].toInt() ushr 1) and 0x3F
                if (nalType == 32 && vps == null) vps = prependStartCode(nal)
                if (nalType == 33 && sps == null) sps = prependStartCode(nal)
                if (nalType == 34 && pps == null) pps = prependStartCode(nal)
            }
            if (vps == null || sps == null || pps == null) return null
            return ByteArrayOutputStream().apply {
                write(vps)
                write(sps)
                write(pps)
            }.toByteArray()
        }

        private fun prependStartCode(nal: ByteArray): ByteArray {
            val out = ByteArray(4 + nal.size)
            out[3] = 1
            System.arraycopy(nal, 0, out, 4, nal.size)
            return out
        }

        private fun buildVideoFormat(keyframe: ByteArray, width: Int, height: Int, isH265: Boolean): MediaFormat? {
            return if (isH265) {
                val csd0 = extractH265Csd(keyframe) ?: return null
                MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height).apply {
                    setByteBuffer("csd-0", ByteBuffer.wrap(csd0))
                }
            } else {
                val csd = extractH264Csd(keyframe) ?: return null
                MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                    setByteBuffer("csd-0", ByteBuffer.wrap(csd.sps))
                    setByteBuffer("csd-1", ByteBuffer.wrap(csd.pps))
                }
            }
        }
    }
}
