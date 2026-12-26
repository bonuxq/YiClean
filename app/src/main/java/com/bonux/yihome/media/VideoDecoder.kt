package com.bonux.yihome.media

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import com.bonux.yihome.p2p.AvFrame
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class VideoStats(
    val width: Int = 0,
    val height: Int = 0,
    val codecLabel: String = "",
    val fps: Int = 0,
    val kbps: Int = 0,
    val lastTimestampSec: Int = 0,
    val isLive: Boolean = true
)

class VideoDecoder(
    private val onStats: (VideoStats) -> Unit = {},
    private val onLog: (String) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    private val queue = LinkedBlockingQueue<AvFrame>(90)
    private val surfaceLock = Any()

    @Volatile
    private var targetSurface: Surface? = null
    @Volatile
    private var surfaceChangedFlag = false
    @Volatile
    private var awaitingKeyFrame = true

    private var worker: Thread? = null
    private var codec: MediaCodec? = null
    private var curWidth = 0
    private var curHeight = 0
    private var curCodecId = 0
    @Volatile
    private var lastSubmittedPtsUs: Long = 0L

    fun setSurface(surface: Surface?) {
        synchronized(surfaceLock) {
            if (targetSurface === surface) return
            targetSurface = surface
            surfaceChangedFlag = true
            awaitingKeyFrame = true
        }
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        awaitingKeyFrame = true
        queue.clear()
        worker = Thread({ decodeLoop() }, "YiVideoDecoder").also { it.start() }
    }

    fun enqueue(frame: AvFrame) {
        if (!running.get() || frame.data.isEmpty()) return
        if (queue.remainingCapacity() == 0) {
            if (frame.isIFrame) {
                queue.clear()
            } else {
                queue.poll()
            }
        }
        queue.offer(frame)
    }

    fun resetStream() {
        queue.clear()
        awaitingKeyFrame = true
        lastSubmittedPtsUs = 0L
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        queue.clear()
        worker?.interrupt()
        worker = null
    }

    private fun decodeLoop() {
        val bufferInfo = MediaCodec.BufferInfo()
        var framesInWindow = 0
        var bytesInWindow = 0L
        var windowStartMs = System.currentTimeMillis()
        var lastTsSec = 0
        var lastIsLive = true

        try {
            while (running.get()) {
                if (surfaceChangedFlag) {
                    synchronized(surfaceLock) {
                        surfaceChangedFlag = false
                        releaseCodec()
                        awaitingKeyFrame = true
                    }
                }

                val frame = try {
                    queue.poll(40, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    break
                } ?: continue

                val surface = targetSurface
                if (surface == null || !surface.isValid) {
                    awaitingKeyFrame = true
                    continue
                }

                if (awaitingKeyFrame) {
                    if (!frame.isIFrame) continue
                    awaitingKeyFrame = false
                }

                val w = if (frame.videoWidth > 0) frame.videoWidth else 1920
                val h = if (frame.videoHeight > 0) frame.videoHeight else 1080
                val codecId = if (frame.codecId == AvFrame.CODEC_VIDEO_H265) {
                    AvFrame.CODEC_VIDEO_H265
                } else {
                    AvFrame.CODEC_VIDEO_H264
                }

                if (codec == null || w != curWidth || h != curHeight || codecId != curCodecId) {
                    if (!configureCodec(surface, w, h, codecId)) {
                        awaitingKeyFrame = true
                        continue
                    }
                }

                val activeCodec = codec ?: continue
                try {
                    val inIdx = activeCodec.dequeueInputBuffer(15_000)
                    if (inIdx >= 0) {
                        val inBuf = activeCodec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            if (frame.data.size <= inBuf.capacity()) {
                                inBuf.put(frame.data)
                                val flags = if (frame.isIFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                                val rawPtsUs = if (frame.presentationTimeUs > 0) {
                                    frame.presentationTimeUs
                                } else {
                                    System.nanoTime() / 1000L
                                }
                                // Keep MediaCodec PTS strictly monotonic across SD clip boundaries / 2x-4x speeds
                                val ptsUs = if (rawPtsUs > lastSubmittedPtsUs) {
                                    rawPtsUs
                                } else {
                                    lastSubmittedPtsUs + 33_333L
                                }
                                lastSubmittedPtsUs = ptsUs
                                activeCodec.queueInputBuffer(inIdx, 0, frame.data.size, ptsUs, flags)
                            } else {
                                activeCodec.queueInputBuffer(inIdx, 0, 0, 0, 0)
                            }
                        }
                    }

                    var outIdx = activeCodec.dequeueOutputBuffer(bufferInfo, 5_000)
                    while (outIdx >= 0) {
                        activeCodec.releaseOutputBuffer(outIdx, true)
                        framesInWindow++
                        outIdx = activeCodec.dequeueOutputBuffer(bufferInfo, 0)
                    }

                    bytesInWindow += frame.data.size
                    lastTsSec = frame.timestampSec
                    lastIsLive = frame.isLive

                    val now = System.currentTimeMillis()
                    val dt = now - windowStartMs
                    if (dt >= 1000L) {
                        val fps = ((framesInWindow * 1000L) / dt).toInt()
                        val kbps = ((bytesInWindow * 8L) / dt).toInt()
                        onStats(
                            VideoStats(
                                width = curWidth,
                                height = curHeight,
                                codecLabel = if (curCodecId == AvFrame.CODEC_VIDEO_H265) "H.265" else "H.264",
                                fps = fps,
                                kbps = kbps,
                                lastTimestampSec = lastTsSec,
                                isLive = lastIsLive
                            )
                        )
                        framesInWindow = 0
                        bytesInWindow = 0L
                        windowStartMs = now
                    }
                } catch (e: Exception) {
                    onLog("VideoCodec decode error: ${e.message}")
                    releaseCodec()
                    awaitingKeyFrame = true
                }
            }
        } finally {
            releaseCodec()
        }
    }

    private fun configureCodec(surface: Surface, width: Int, height: Int, codecId: Int): Boolean {
        releaseCodec()
        val mime = if (codecId == AvFrame.CODEC_VIDEO_H265) {
            MediaFormat.MIMETYPE_VIDEO_HEVC
        } else {
            MediaFormat.MIMETYPE_VIDEO_AVC
        }
        return try {
            val format = MediaFormat.createVideoFormat(mime, width, height)
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 1024)
            val created = MediaCodec.createDecoderByType(mime)
            created.configure(format, surface, null, 0)
            created.start()
            codec = created
            curWidth = width
            curHeight = height
            curCodecId = codecId
            onLog("MediaCodec configured: $mime ${width}x${height}")
            true
        } catch (e: Exception) {
            onLog("MediaCodec configure failed ($mime ${width}x${height}): ${e.message}")
            releaseCodec()
            false
        }
    }

    private fun releaseCodec() {
        val c = codec ?: return
        codec = null
        runCatching { c.stop() }
        runCatching { c.release() }
    }
}
