package com.bonux.yihome.media

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import com.bonux.yihome.R
import java.util.concurrent.atomic.AtomicBoolean

class TalkbackEncoder(
    private val context: Context,
    private val onEncodedAacFrame: (ByteArray) -> Unit,
    private val onError: (String) -> Unit = {},
    private val onLog: (String) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    private var worker: Thread? = null

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        val t = Thread({ encodeLoop() }, "YiTalkbackEncoder")
        worker = t
        t.start()
        return true
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        worker?.interrupt()
        worker = null
    }

    @SuppressLint("MissingPermission")
    private fun encodeLoop() {
        var recorder: AudioRecord? = null
        var aec: AcousticEchoCanceler? = null
        var ns: NoiseSuppressor? = null
        var encoder: MediaCodec? = null

        try {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                onError(context.getString(R.string.media_mic_open_failed))
                return
            }

            if (AcousticEchoCanceler.isAvailable()) {
                aec = runCatching {
                    AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
                }.getOrNull()
            }
            if (NoiseSuppressor.isAvailable()) {
                ns = runCatching {
                    NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
                }.getOrNull()
            }

            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNELS)
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            format.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192)

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            recorder.startRecording()
            onLog("TalkbackEncoder started (${SAMPLE_RATE}Hz AAC-LC ${BIT_RATE / 1000}kbps)")

            val pcmBuf = ByteArray(2048)
            val info = MediaCodec.BufferInfo()
            var totalSamples = 0L

            while (running.get()) {
                val read = recorder.read(pcmBuf, 0, pcmBuf.size)
                if (read <= 0) {
                    if (read < 0) break
                    continue
                }

                val inIdx = encoder.dequeueInputBuffer(10_000)
                if (inIdx >= 0) {
                    val inBuf = encoder.getInputBuffer(inIdx)
                    if (inBuf != null) {
                        inBuf.clear()
                        val toCopy = minOf(read, inBuf.remaining())
                        inBuf.put(pcmBuf, 0, toCopy)
                        val ptsUs = (totalSamples * 1_000_000L) / SAMPLE_RATE
                        totalSamples += toCopy / 2
                        encoder.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
                    }
                }

                var outIdx = encoder.dequeueOutputBuffer(info, 10_000)
                while (outIdx >= 0) {
                    val outBuf = encoder.getOutputBuffer(outIdx)
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (!isConfig && outBuf != null && info.size > 0) {
                        val packet = ByteArray(7 + info.size)
                        writeAdtsHeader(packet, packet.size, FREQ_IDX_16000, CHANNELS)
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        outBuf.get(packet, 7, info.size)
                        onEncodedAacFrame(packet)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    outIdx = encoder.dequeueOutputBuffer(info, 0)
                }
            }
        } catch (t: Throwable) {
            if (running.get()) {
                onLog("TalkbackEncoder error: ${t.message}")
                onError(context.getString(R.string.media_mic_error_fmt, t.message ?: t.javaClass.simpleName))
            }
        } finally {
            running.set(false)
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { aec?.release() }
            runCatching { ns?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            onLog("TalkbackEncoder stopped")
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHANNELS = 1
        const val BIT_RATE = 32_000
        const val FREQ_IDX_16000 = 8

        fun writeAdtsHeader(packet: ByteArray, fullLength: Int, freqIdx: Int, channels: Int) {
            val profile = 2 // AAC-LC (ADTS stores profile - 1 = 1)
            packet[0] = 0xFF.toByte()
            packet[1] = 0xF1.toByte()
            packet[2] = (((profile - 1) shl 6) or (freqIdx shl 2) or (channels ushr 2)).toByte()
            packet[3] = (((channels and 3) shl 6) or (fullLength ushr 11)).toByte()
            packet[4] = ((fullLength and 0x7FF) ushr 3).toByte()
            packet[5] = (((fullLength and 7) shl 5) or 0x1F).toByte()
            packet[6] = 0xFC.toByte()
        }
    }
}
