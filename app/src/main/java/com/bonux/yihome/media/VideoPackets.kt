package com.bonux.yihome.media

import com.bonux.yihome.p2p.AvFrame
import java.io.ByteArrayOutputStream

/** No decoded pixels here. Keep the camera's compressed slices intact. */
object VideoPackets {
    fun split(bytes: ByteArray): List<ByteArray> {
        val nals = ArrayList<ByteArray>()
        var zeros = 0
        var start = -1
        for (i in bytes.indices) {
            when (bytes[i].toInt()) {
                0 -> { zeros++; continue }
                1 -> if (zeros >= 2) {
                    if (start >= 0 && i - zeros > start) nals.add(bytes.copyOfRange(start, i - zeros))
                    start = i + 1
                }
            }
            zeros = 0
        }
        if (start >= 0) {
            if (start < bytes.size) nals.add(bytes.copyOfRange(start, bytes.size))
            return nals
        }
        // Some transports send length-prefixed samples instead of start codes.
        var pos = 0
        while (pos + 4 <= bytes.size) {
            var size = 0
            repeat(4) { size = (size shl 8) or (bytes[pos++].toInt() and 255) }
            if (size !in 1..(bytes.size - pos)) return emptyList()
            nals.add(bytes.copyOfRange(pos, pos + size))
            pos += size
        }
        return if (pos == bytes.size) nals else emptyList()
    }

    fun annexB(units: List<ByteArray>): ByteArray = ByteArrayOutputStream().apply {
        for (nal in units) {
            write(byteArrayOf(0, 0, 0, 1))
            write(nal)
        }
    }.toByteArray()
}

data class Packet(val key: Boolean, val sample: ByteArray, val headers: ByteArray?, val types: List<Int>)

/** Parameter sets may have arrived before Record, or in separate packets. */
class HeaderCache {
    private val config = mutableMapOf<Int, ByteArray>()
    private var format = ""
    @Synchronized fun clear() { format = ""; config.clear() }

    @Synchronized fun parse(frame: AvFrame): Packet {
        val hevc = frame.isH265
        val id = "${frame.codecId}:${frame.videoWidth}:${frame.videoHeight}"
        if (frame.videoWidth > 0 && frame.videoHeight > 0 && id != format) {
            config.clear()
            format = id
        }
        val required = if (hevc) listOf(32, 33, 34) else listOf(7, 8)
        val nals = VideoPackets.split(frame.data)
        val types = nals.map { if (hevc) (it[0].toInt() ushr 1) and 63 else it[0].toInt() and 31 }
        val slices = ArrayList<ByteArray>()
        types.forEachIndexed { index, type ->
            if (type in required) config[type] = nals[index]
            if (if (hevc) type in 0..31 else type in 1..5) slices.add(nals[index])
        }
        val key = types.any { if (hevc) it in 16..21 else it == 5 }
        val headers = if (key && required.all { it in config })
            VideoPackets.annexB(required.map { config.getValue(it) }) else null
        return Packet(key, VideoPackets.annexB(slices), headers, types)
    }
}

data class ClipRange(val start: Long, val end: Long) {
    init { require(end > start) }
    val duration get() = end - start
}

/** Use the camera clock for clip limits, even when the network delivers frames in bursts. */
class ArchiveClock(private val range: ClipRange) {
    private var synchronizedToArchive = false
    fun position(rawMs: Long, key: Boolean): Long? {
        if (rawMs < 1_500_000_000_000L) return null
        if (!synchronizedToArchive) {
            if (!key) return null
            if (rawMs - range.start !in -65000L..65000L) return null
            synchronizedToArchive = true
        }
        return rawMs
    }
}

// Some YI firmwares send the low 32 bits of epoch milliseconds, not a fraction.
fun AvFrame.cameraMs(): Long {
    val base = (timestampSec.toLong() and 0xffffffffL) * 1000L
    val diff = timestampMs - base.toInt()
    return base + when {
        diff in 0..999 -> diff
        timestampMs in 0..999 -> timestampMs
        else -> 0
    }
}

data class AudioUnit(val timeMs: Long, val rate: Int, val channels: Int, val config: ByteArray, val data: ByteArray)

fun audioUnits(frame: AvFrame): List<AudioUnit> {
    val bytes = frame.data
    if (bytes.isEmpty()) return emptyList()
    val result = ArrayList<AudioUnit>()
    var offset = 0
    while (offset < bytes.size) {
        val remaining = bytes.size - offset
        val adts = remaining >= 7 && bytes[offset].toInt() == -1 && bytes[offset+1].toInt() and 0xf6 == 0xf0
        if (!adts && (offset != 0 || frame.codecId != AvFrame.CODEC_AUDIO_AAC)) return emptyList()
        val size = if (adts) ((bytes[offset+3].toInt() and 3) shl 11) or
            ((bytes[offset+4].toInt() and 255) shl 3) or ((bytes[offset+5].toInt() and 255) ushr 5)
            else remaining
        if (size !in 1..remaining) return emptyList()
        val parsed = AudioDecoder.parseAacPacket(bytes.copyOfRange(offset, offset+size))
        if (parsed.payloadLength <= 0) return emptyList()
        result.add(AudioUnit(frame.cameraMs() + result.size * 1024000L / parsed.sampleRate,
            parsed.sampleRate, parsed.channelCount, parsed.audioSpecificConfig,
            bytes.copyOfRange(offset + parsed.payloadOffset, offset + size)))
        offset += size
    }
    return result
}
