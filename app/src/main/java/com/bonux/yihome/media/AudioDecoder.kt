package com.bonux.yihome.media

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import com.bonux.yihome.p2p.AvFrame
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class AudioDecoder(
    private val onLog: (String) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    private val queue = LinkedBlockingQueue<AvFrame>(16)

    private var worker: Thread? = null
    private var codec: MediaCodec? = null
    private var audioTrack: AudioTrack? = null
    private var configuredSampleRate = 0
    private var configuredChannels = 0

    fun start() {
        if (!running.compareAndSet(false, true)) return
        queue.clear()
        worker = Thread({ decodeLoop() }, "YiAudioDecoder").also { it.start() }
    }

    fun enqueue(frame: AvFrame) {
        if (!running.get() || frame.data.isEmpty()) return
        if (queue.remainingCapacity() == 0) {
            queue.poll()
        }
        queue.offer(frame)
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        queue.clear()
        worker?.interrupt()
        worker = null
    }

    private fun decodeLoop() {
        val info = MediaCodec.BufferInfo()
        try {
            while (running.get()) {
                val frame = try {
                    queue.poll(50, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    break
                } ?: continue

                if (frame.codecId == AvFrame.CODEC_AUDIO_PCM_G711) {
                    playRawPcm(frame.data)
                    continue
                }

                // Default / AAC (codecId 138)
                val parsed = parseAacPacket(frame.data)
                if (parsed.payloadLength <= 0) continue

                if (codec == null ||
                    parsed.sampleRate != configuredSampleRate ||
                    parsed.channelCount != configuredChannels
                ) {
                    if (!configureAac(parsed.sampleRate, parsed.channelCount, parsed.audioSpecificConfig)) {
                        continue
                    }
                }

                val activeCodec = codec ?: continue
                try {
                    val inIdx = activeCodec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = activeCodec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            inBuf.put(frame.data, parsed.payloadOffset, parsed.payloadLength)
                            activeCodec.queueInputBuffer(
                                inIdx,
                                0,
                                parsed.payloadLength,
                                System.nanoTime() / 1000L,
                                0
                            )
                        }
                    }

                    var outIdx = activeCodec.dequeueOutputBuffer(info, 10_000)
                    while (outIdx >= 0) {
                        val outBuf = activeCodec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val pcm = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.get(pcm)
                            audioTrack?.write(pcm, 0, pcm.size)
                        }
                        activeCodec.releaseOutputBuffer(outIdx, false)
                        outIdx = activeCodec.dequeueOutputBuffer(info, 0)
                    }
                } catch (e: Exception) {
                    onLog("AudioCodec error: ${e.message}")
                    releaseAll()
                }
            }
        } finally {
            releaseAll()
        }
    }

    private fun playRawPcm(data: ByteArray) {
        if (audioTrack == null || configuredSampleRate != 8000 || configuredChannels != 1) {
            releaseTrack()
            setupTrack(8000, 1)
            configuredSampleRate = 8000
            configuredChannels = 1
        }
        audioTrack?.write(data, 0, data.size)
    }

    private fun configureAac(sampleRate: Int, channels: Int, csd0: ByteArray): Boolean {
        releaseAll()
        return try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels)
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            format.setInteger(MediaFormat.KEY_IS_ADTS, 0)
            format.setByteBuffer("csd-0", ByteBuffer.wrap(csd0))
            val dec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            dec.configure(format, null, null, 0)
            dec.start()
            codec = dec
            setupTrack(sampleRate, channels)
            configuredSampleRate = sampleRate
            configuredChannels = channels
            onLog("AudioDecoder AAC configured: ${sampleRate}Hz ch=$channels")
            true
        } catch (e: Exception) {
            onLog("AudioDecoder configure failed: ${e.message}")
            releaseAll()
            false
        }
    }

    private fun setupTrack(sampleRate: Int, channels: Int) {
        val channelMask = if (channels >= 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(4096)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuf * 2)
            .build()
        track.play()
        audioTrack = track
    }

    private fun releaseTrack() {
        val t = audioTrack ?: return
        audioTrack = null
        runCatching { t.stop() }
        runCatching { t.release() }
    }

    private fun releaseAll() {
        val c = codec
        codec = null
        if (c != null) {
            runCatching { c.stop() }
            runCatching { c.release() }
        }
        releaseTrack()
    }

    data class ParsedAac(
        val sampleRate: Int,
        val channelCount: Int,
        val audioSpecificConfig: ByteArray,
        val payloadOffset: Int,
        val payloadLength: Int
    )

    companion object {
        private val ADTS_SAMPLE_RATES = intArrayOf(
            96000, 88200, 64000, 48000, 44100, 32000,
            24000, 22050, 16000, 12000, 11025, 8000, 7350
        )

        fun parseAacPacket(data: ByteArray): ParsedAac {
            // Detect ADTS header (syncword 0xFFF)
            if (data.size >= 7 &&
                (data[0].toInt() and 0xFF) == 0xFF &&
                (data[1].toInt() and 0xF0) == 0xF0
            ) {
                val protectionAbsent = data[1].toInt() and 0x01
                val headerSize = if (protectionAbsent == 1) 7 else 9
                val profile = ((data[2].toInt() and 0xC0) ushr 6) + 1 // 2 = AAC-LC
                val freqIdx = (data[2].toInt() and 0x3C) ushr 2
                val chanCfg = (((data[2].toInt() and 0x01) shl 2) or ((data[3].toInt() and 0xC0) ushr 6))
                    .coerceIn(1, 2)
                val sampleRate = ADTS_SAMPLE_RATES.getOrElse(freqIdx) { 16000 }
                val csd0 = byteArrayOf(
                    (((profile shl 3) or (freqIdx ushr 1)) and 0xFF).toByte(),
                    ((((freqIdx and 0x01) shl 7) or (chanCfg shl 3)) and 0xFF).toByte()
                )
                return ParsedAac(
                    sampleRate = sampleRate,
                    channelCount = chanCfg,
                    audioSpecificConfig = csd0,
                    payloadOffset = headerSize,
                    payloadLength = (data.size - headerSize).coerceAtLeast(0)
                )
            }
            // Raw AAC-LC 16 kHz mono fallback (objectType=2, freqIdx=8, channels=1 -> 0x14 0x08)
            return ParsedAac(
                sampleRate = 16000,
                channelCount = 1,
                audioSpecificConfig = byteArrayOf(0x14, 0x08),
                payloadOffset = 0,
                payloadLength = data.size
            )
        }
    }
}
