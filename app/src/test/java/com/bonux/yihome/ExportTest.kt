package com.bonux.yihome

import com.bonux.yihome.media.*
import com.bonux.yihome.p2p.AvFrame
import com.bonux.yihome.p2p.YiIoCtrl
import com.bonux.yihome.ui.parseInterval
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ExportTest {
    private fun frame(vararg bytes: Int) = AvFrame(78,0,1,1,0,1920,1080,1710000000,0,
        bytes.map { it.toByte() }.toByteArray())

    @Test fun splitHeadersAndUnflaggedIdr() {
        val c = HeaderCache()
        val sps = frame(0,0,0,1,103,66,33,12)
        val pps = frame(0,0,1,104,224,1)
        val idr = frame(0,0,1,101,12,23,34)
        c.parse(sps)
        c.parse(pps)
        val sample = c.parse(idr)
        assertTrue(sample.key)
        assertNotNull(Mp4ClipRecorder.extractH264Csd(sample.headers!!))
        assertArrayEquals(byteArrayOf(0,0,0,1,101,12,23,34), sample.sample)
        c.clear()
        assertNull(c.parse(idr).headers)
    }

    @Test fun noDeltaFrameStart() {
        val f = frame(0,0,0,1,65,21,32,1)
        assertFalse(HeaderCache().parse(f).key)
    }

    @Test fun midnightAndValidation() {
        val day = LocalDate.of(2026,12,27)
        val zone = ZoneId.of("Europe/Warsaw")
        assertEquals(13000L, parseInterval(day,"23:59:54","000007",zone)!!.duration)
        assertNull(parseInterval(day,"00:00","00:00",zone))
        assertNull(parseInterval(day,"24:42","01:00",zone))
        assertNull(parseInterval(LocalDate.of(2026,3,29),"02:30","03:05",zone))
        assertNull(parseInterval(LocalDate.of(2026,10,25),"02:30","03:05",zone))
    }

    @Test fun cameraClockRequiresSync() {
        val t = 1710000000000L
        val clock = ArchiveClock(ClipRange(t, t + 30000))
        assertNull(clock.position(t, false))
        assertNull(clock.position(0, true))
        assertEquals(t, clock.position(t, true))
        assertEquals(t + 30000, clock.position(t + 30000, false))
    }

    @Test fun epochMillisWrapAroundAndFractions() {
        fun packet(sec: Int, ms: Int) = AvFrame(138, 0, 1, 0, 0, 0, 0, sec, ms, byteArrayOf())
        val t = 1710000000000L
        assertEquals(t+150,packet((t/1000).toInt(), (t+150).toInt()).cameraMs())
        assertEquals(t+87,packet((t/1000).toInt(), 87).cameraMs())
        val wrap = 1760936591000L  // low 32 bits of epoch milliseconds roll over 360 ms into this second
        assertEquals(wrap+999,packet((wrap/1000).toInt(),(wrap+999).toInt()).cameraMs())
    }

    @Test fun copyAacWithoutEncoding() {
        // ADTS AAC-LC, 16 kHz, mono, two short access units with distinct payloads.
        fun packet(bytes: ByteArray) = AvFrame(138,0,1,1,0,0,0,1710000000,0,bytes)
        val head = byteArrayOf(-1,-15,96,64,1,95,-4)
        val a = byteArrayOf(21,22,23)
        val b = byteArrayOf(31,32,33)
        val frames = audioUnits(packet(head+a+head+b))
        assertEquals(2, frames.size)
        assertEquals(16000, frames[0].rate)
        assertEquals(1, frames[0].channels)
        assertArrayEquals(byteArrayOf(20,8), frames[0].config)
        assertArrayEquals(a, frames[0].data)
        assertArrayEquals(b, frames[1].data)
        assertEquals(64L, frames[1].timeMs-frames[0].timeMs)
        assertTrue(audioUnits(packet(head)).isEmpty())
        assertArrayEquals(a, audioUnits(packet(a)).single().data)
    }

    @Test fun hevcAndLengthPrefixedFrames() {
        val c = HeaderCache()
        val h = byteArrayOf(0,0,1,64,1,12,0,0,1,66,1,1,0,0,1,68,1,2)
        val picture = byteArrayOf(38,1,43,89)
        val v = c.parse(AvFrame(81,0,1,1,0,1920,1080,1710000000,0,h+byteArrayOf(0,0,1)+picture))
        assertTrue(v.key)
        assertNotNull(v.headers)
        assertArrayEquals(byteArrayOf(0,0,0,1)+picture,v.sample)
        assertArrayEquals(picture, VideoPackets.split(byteArrayOf(0,0,0,4)+picture).single())
    }

    @Test fun liveAndArchiveAgreeOnHighQuality() {
        for ((quality, wire) in listOf(YiIoCtrl.RESOLUTION_HD to 1, YiIoCtrl.RESOLUTION_SD to 2)) {
            assertEquals(wire, YiIoCtrl.buildTnpStartRealtime(3, quality)[1].toInt())
            assertEquals(wire, YiIoCtrl.buildTnpStartRecord(3, quality, 1710000000000L, true)[1].toInt())
            assertEquals(wire, YiIoCtrl.buildSetResolution(quality, 3, true)[3].toInt())
        }
    }
}
