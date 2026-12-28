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
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Mp4ClipRecorder(
    private val context: Context,
    private val cameraName: String,
    val range: ClipRange? = null,
    private val onLog: (String) -> Unit = {}
) {
    private val clock = range?.let { ArchiveClock(it) }
    private val resolver = context.contentResolver
    private var uri: android.net.Uri? = null
    private var fileName = ""
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var frames = 0
    private var firstCameraMs = 0L
    private var lastPts = -1L
    private var lastArrival = 0L
    private var codec = 0
    private var done = false
    @Volatile var failure: String? = null
        private set
    @Volatile var finished = false
        private set
    @Volatile var lastProgress = SystemClock.elapsedRealtime()
        private set
    @Volatile var progressMs = 0L
        private set
    @Volatile var started = false
        private set
    @Volatile var partial = false
        private set

    private data class Video(val frame: AvFrame, val packet: Packet, val time: Long, val arrival: Long)
    private val videoQueue = ArrayDeque<Video>()
    private val audioQueue = ArrayDeque<AudioUnit>()
    private var audioTrack = -1
    private var audioCount = 0
    private var audioStart = 0L
    private var lastAudioPts = -1L
    private var lastVideoMs = 0L
    private var audioConfig: AudioUnit? = null
    val hasAudio get() = audioCount > 0

    // The camera delivers audio on an independent channel. Freeze video at
    // Stop but accept late AAC packets up to the last video frame.
    @Synchronized fun finishVideo() {
        finished = true
    }

    @Synchronized fun waitingForAudio(): Boolean =
        !done && failure == null && audioTrack >= 0 && lastPts > lastAudioPts + 64000L

    @Synchronized fun writeAudioFrame(frame: AvFrame) {
        if (done || failure != null) return
        try {
            val units = audioUnits(frame)
            for (unit in units) {
                if (range != null && unit.timeMs !in range.start until range.end) continue
                audioQueue.addLast(unit)
                if (audioQueue.size > 200) audioQueue.removeFirst()
            }
            startWhenReady()
            drainAudio()
        } catch (e: Exception) {
            failure = e.message ?: "Audio write failed"
            finished = true
        }
    }

    private fun startWhenReady(force: Boolean = false) {
        if (started || videoQueue.isEmpty()) return
        val first = videoQueue.first()
        audioQueue.removeAll { it.timeMs < first.time || it.timeMs > lastVideoMs + 3000L }
        val a = audioQueue.firstOrNull()
        if (!force && a == null && videoQueue.size < 100 && lastVideoMs - first.time < 3000L) return
        audioConfig = a
        open(first.frame, first.packet.headers!!, first.time)
        while (videoQueue.isNotEmpty()) writeSample(videoQueue.removeFirst())
        drainAudio()
    }

    private fun drainAudio() {
        val config = audioConfig ?: return
        if (!started || audioTrack < 0) return
        while (audioQueue.isNotEmpty() && audioQueue.first().timeMs <= lastVideoMs + 45) {
            val unit = audioQueue.removeFirst()
            if (unit.timeMs < firstCameraMs || !unit.config.contentEquals(config.config)) continue
            val raw = (unit.timeMs - firstCameraMs) * 1000L
            if (audioCount == 0) audioStart = raw
            val pts = audioStart + audioCount * 1024000000L / unit.rate
            // Preserve gaps in source time; do not generate or stretch samples.
            if (raw - pts > 250000L) audioStart += raw - pts
            val actual = audioStart + audioCount * 1024000000L / unit.rate
            val info = MediaCodec.BufferInfo().apply {
                set(0, unit.data.size, actual, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            }
            muxer!!.writeSampleData(audioTrack, ByteBuffer.wrap(unit.data), info)
            lastAudioPts = actual
            audioCount++
        }
    }

    private fun open(frame: AvFrame, headers: ByteArray, startMs: Long) {
        val format = buildVideoFormat(headers, frame.videoWidth.takeIf { it > 0 } ?: 1920,
            frame.videoHeight.takeIf { it > 0 } ?: 1080, frame.isH265) ?: error("Missing video configuration")
        val name = cameraName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifBlank { "YiCam" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
            .format(Date(if (range == null) System.currentTimeMillis() else startMs))
        val resolution = if (frame.videoHeight > 0) "_${frame.videoHeight}p" else ""
        fileName = "YiClean_${name}_$stamp$resolution.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/YiClean")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val out = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Cannot create MP4")
        uri = out
        val m = resolver.openFileDescriptor(out, "rw")?.use {
            MediaMuxer(it.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } ?: error("Cannot open MP4")
        muxer = m
        track = m.addTrack(format)
        audioConfig?.let { a ->
            val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, a.rate, a.channels)
            af.setByteBuffer("csd-0", ByteBuffer.wrap(a.config))
            audioTrack = m.addTrack(af)
        }
        m.start()
        codec = frame.codecId
        firstCameraMs = startMs
        started = true
    }

    @Synchronized fun writeVideoFrame(frame: AvFrame, packet: Packet, archive: Boolean) {
        if (done || finished || (range != null && !archive)) return
        try {
            val now = SystemClock.elapsedRealtime()
            val rawMs = frame.cameraMs()
            val time = if (clock == null) rawMs else clock.position(rawMs, packet.key) ?: return
            if (range != null) {
                if (time < range.start) return
                if (time >= range.end) {
                    if (time - range.end > 2000) partial = true
                    finished = true
                    return
                }
                if (time - range.start > progressMs) {
                    if (time - range.start - progressMs > 3000) partial = true
                    progressMs = time - range.start
                    lastProgress = now
                }
            }
            if (packet.sample.isEmpty()) return
            val v = Video(frame, packet, time, now)
            if (!started) {
                if (videoQueue.isEmpty()) {
                    if (!packet.key || packet.headers == null) return
                    if (range != null && time - range.start > 3000) partial = true
                }
                lastVideoMs = time
                videoQueue.addLast(v)
                startWhenReady()
            } else {
                lastVideoMs = time
                writeSample(v)
                drainAudio()
            }
        } catch (e: Exception) {
            failure = e.message ?: "MP4 write failed"
            finished = true
        }
    }

    private fun writeSample(v: Video) {
        val (frame, packet, time, now) = v
        check(frame.codecId == codec) { "Video format changed" }
        val sourceUs = (time - firstCameraMs) * 1000L
        val elapsedUs = (now - lastArrival).coerceIn(1, 200) * 1000
        val pts = when {
            frames == 0 -> 0L
            sourceUs > lastPts -> sourceUs
            else -> lastPts + elapsedUs
        }
        val info = MediaCodec.BufferInfo().apply {
            set(0, packet.sample.size, pts, if (packet.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
        }
        muxer!!.writeSampleData(track, ByteBuffer.wrap(packet.sample), info)
        lastArrival = now
        lastPts = pts
        frames++
        if (range == null || frames == 1) lastProgress = now
    }

    @Synchronized fun stopAndSave(): Result<String> {
        if (done) return Result.failure(IllegalStateException("Recorder already closed"))
        done = true
        if (failure == null) runCatching { startWhenReady(force = true); drainAudio() }
            .onFailure { failure = it.message ?: "Failed to write streams" }
        val m = muxer
        muxer = null
        val out = uri
        return try {
            failure?.let { error(it) }
            if (frames == 0 || m == null || out == null) {
                error(if (range == null) context.getString(R.string.media_rec_no_keyframe)
                      else "No decodable video in this range. Check the timeline or try a longer interval.")
            }
            m.stop()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                check(resolver.update(out, ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }, null, null) == 1) { "Could not publish video" }
            }
            android.util.Log.i("YiExport", "saved frames=$frames audio=$audioCount audioUs=$lastAudioPts durationUs=$lastPts partial=$partial")
            onLog("MP4 saved ($frames frames)")
            Result.success(fileName)
        } catch (e: Exception) {
            out?.let { runCatching { resolver.delete(it, null, null) } }
            Result.failure(e)
        } finally {
            runCatching { m?.release() }
        }
    }

    companion object {
        data class H264Csd(val sps: ByteArray, val pps: ByteArray)

        fun splitAnnexBNals(data: ByteArray) = VideoPackets.split(data)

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
