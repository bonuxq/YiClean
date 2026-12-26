package com.bonux.yihome

import com.bonux.yihome.cloud.P2pTransportType
import com.bonux.yihome.cloud.YiCloudClient
import com.bonux.yihome.cloud.YiCloudException
import com.bonux.yihome.cloud.YiCrypto
import org.json.JSONObject
import com.bonux.yihome.media.AudioDecoder
import com.bonux.yihome.media.Mp4ClipRecorder
import com.bonux.yihome.media.TalkbackEncoder
import com.bonux.yihome.ui.AppLanguage
import com.bonux.yihome.p2p.AvFrame
import com.bonux.yihome.p2p.PtzDirection
import com.bonux.yihome.p2p.STimeDay
import com.bonux.yihome.p2p.TnpFrameHead
import com.bonux.yihome.p2p.TnpHead
import com.bonux.yihome.p2p.TnpIoCtrlHead
import com.bonux.yihome.p2p.YiByteOrder
import com.bonux.yihome.p2p.YiIoCtrl
import com.bonux.yihome.p2p.YiTimeUtil
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class YiProtocolTest {

    @Test
    fun loginPasswordHmacIsDeterministicBase64() {
        val hash = YiCrypto.hashLoginPassword("TestPass123!")
        assertTrue(hash.isNotBlank())
        assertEquals(44, hash.length) // 32-byte SHA-256 in Base64 = 44 chars
        assertEquals(hash, YiCrypto.hashLoginPassword("TestPass123!"))
    }

    @Test
    fun devicePasswordAesRoundTrip() {
        val uid = "ABCD1234EFGH5678XYZ"
        val key = uid.substring(0, 16).toByteArray(Charsets.UTF_8)
        val plain = "wezTmnPjtF9915l"
        val encCipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        encCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val hex = encCipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        assertEquals(plain, YiCrypto.decryptDevicePassword(uid, hex))
        assertEquals("888888", YiCrypto.decryptDevicePassword(uid, ""))
    }

    @Test
    fun p2pAuthPasswordIs15Chars() {
        val auth = YiCrypto.computeP2pAuthPassword("abc123456789012", "wezTmnPjtF9915l")
        assertEquals(15, auth.length)
    }

    @Test
    fun videoIFrameAesDecryptionRoundTrip() {
        val pwd = "wezTmnPjtF9915l" // 15 chars -> + "0" = 16 bytes
        val key = "${pwd}0".toByteArray(Charsets.US_ASCII)
        val original = ByteArray(64) { it.toByte() }
        val encrypted = original.copyOf()

        val enc = Cipher.getInstance("AES/ECB/NoPadding")
        enc.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        System.arraycopy(enc.doFinal(encrypted, 4, 16), 0, encrypted, 4, 16)
        System.arraycopy(enc.doFinal(encrypted, 20, 16), 0, encrypted, 20, 16)

        YiCrypto.decryptVideoIFrameInPlace(encrypted, pwd)
        assertArrayEquals(original, encrypted)
    }

    @Test
    fun audioFrameAesEncryptDecryptRoundTrip() {
        val pwd = "wezTmnPjtF9915l"
        val original = ByteArray(53) { (it * 7 + 3).toByte() } // 3 full 16-byte blocks + 5 tail bytes
        val buf = original.copyOf()

        YiCrypto.encryptAudioFrameInPlace(buf, pwd)
        // First 48 bytes must differ, last 5 bytes remain untouched
        assertFalse(original.copyOf(48).contentEquals(buf.copyOf(48)))
        assertArrayEquals(original.copyOfRange(48, 53), buf.copyOfRange(48, 53))

        YiCrypto.decryptAudioFrameInPlace(buf, pwd)
        assertArrayEquals(original, buf)
    }

    @Test
    fun tnpHeadAndIoCtrlFramingRoundTrip() {
        val head = TnpHead(version = 2, ioType = TnpHead.IO_TYPE_COMMAND, abilityRet = 0, dataSize = 52)
        val parsed = TnpHead.parse(head.toBytes(bigEndian = true), bigEndian = true)
        assertEquals(2.toByte(), parsed.version)
        assertEquals(TnpHead.IO_TYPE_COMMAND, parsed.ioType)
        assertEquals(52, parsed.dataSize)

        val ioBytes = TnpIoCtrlHead.buildSendHeader(
            commandType = YiIoCtrl.IOTYPE_USER_IPCAM_TNP_START_REALTIME,
            commandNumber = 7,
            payloadSize = 4,
            authUserOrNonce = "abcdefg12345678",
            authPassword = "0123456789ABCDE",
            bigEndian = true
        )
        assertEquals(40, ioBytes.size)
        val parsedIo = TnpIoCtrlHead.parse(ioBytes, bigEndian = true)
        assertEquals(YiIoCtrl.IOTYPE_USER_IPCAM_TNP_START_REALTIME, parsedIo.commandType)
        assertEquals(7.toShort(), parsedIo.commandNumber)
        assertEquals(4.toShort(), parsedIo.dataSize)
    }

    @Test
    fun tnpAudioSendHeaderLayout() {
        val header = TnpFrameHead.buildAudioSendHeader(timestamp = 12340, bigEndian = true)
        assertEquals(24, header.size)
        assertEquals(AvFrame.CODEC_AUDIO_AAC, YiByteOrder.readShort(header, 0, true).toInt() and 0xFFFF)
        assertEquals(2.toByte(), header[2])
        assertEquals(12340, YiByteOrder.readInt(header, 12, true))
    }

    @Test
    fun tnpEventListAndSdIndexParsing() {
        val resp = ByteArray(12 + 12)
        System.arraycopy(YiByteOrder.shortToBytes(1, bigEndian = true), 0, resp, 0, 2)
        val time = STimeDay(2026, 12, 26, 7, 14, 30, 0).toBytes(bigEndian = true)
        System.arraycopy(time, 0, resp, 12, 8)
        System.arraycopy(YiByteOrder.intToBytes(180, bigEndian = true), 0, resp, 20, 4)

        val segments = YiIoCtrl.parseTnpEventListResp(resp, bigEndian = true, isUtc = true)
        assertEquals(1, segments.size)
        assertEquals(180, segments[0].durationSec)

        // SD Index (5137): 4-byte count + 12 bytes per day (category, starttimeSec, duration)
        val idxResp = ByteArray(4 + 2 * 12)
        System.arraycopy(YiByteOrder.intToBytes(2, bigEndian = true), 0, idxResp, 0, 4)
        System.arraycopy(YiByteOrder.intToBytes(1_766_707_200, bigEndian = true), 0, idxResp, 4 + 4, 4)
        System.arraycopy(YiByteOrder.intToBytes(1_766_793_600, bigEndian = true), 0, idxResp, 4 + 12 + 4, 4)
        val days = YiIoCtrl.parseTnpSdIndexResp(idxResp, bigEndian = true)
        assertEquals(2, days.size)
        assertEquals(1_766_707_200_000L, days[0])
        assertEquals(1_766_793_600_000L, days[1])
    }

    @Test
    fun deviceInfoRespV1AndV2Parsing() {
        // Test hwVer != 1 with PTZ section (88 bytes)
        val data = ByteArray(88)
        data[0] = 5 // interface_version >= 4
        data[2] = 1 // tfstat = OK
        data[8] = 0 // hardware_version = 0 (v1 layout with extended PTZ)
        data[9] = 1 // is_utc_time = 1
        data[10] = 3 // day_night_mode = Always On
        System.arraycopy(YiByteOrder.intToBytes(30_000, true), 0, data, 40, 4) // total MB
        System.arraycopy(YiByteOrder.intToBytes(12_000, true), 0, data, 44, 4) // free MB
        data[48] = 0 // camera on
        data[49] = 1 // LED off
        data[54] = 1 // flipped 180
        data[56] = 2 // 2 presets
        data[60] = 1 // preset #1
        data[61] = 4 // preset #4
        data[68] = 1 // motion tracking ON

        val info = YiIoCtrl.parseDeviceInfoResp(data, bigEndian = true, defaultIsUtc = true)
        assertNotNull(info)
        info!!
        assertTrue(info.isUtc)
        assertEquals(30_000, info.sdTotalMb)
        assertEquals(12_000, info.sdFreeMb)
        assertFalse(info.cameraOff)
        assertTrue(info.ledOff)
        assertTrue(info.flipped)
        assertEquals(3, info.dayNightMode)
        assertEquals(listOf(1, 4), info.presets)
        assertTrue(info.motionTracking)
        assertTrue(info.hasPtzSection)
    }

    @Test
    fun ptzCommandsAndPresetParsing() {
        val dirBytes = YiIoCtrl.buildPtzDirection(PtzDirection.RIGHT_UP, speed = 0, bigEndian = true)
        assertEquals(8, dirBytes.size)
        assertEquals(7, YiByteOrder.readInt(dirBytes, 0, true))

        val speedBytes = YiIoCtrl.buildSetPlaySpeed(speed = 4, useCount = 9, bigEndian = true)
        assertEquals(4, YiByteOrder.readInt(speedBytes, 0, true))
        assertEquals(9, YiByteOrder.readInt(speedBytes, 4, true))

        val presetResp = ByteArray(16)
        presetResp[4] = 3
        presetResp[8] = 1
        presetResp[9] = 2
        presetResp[10] = 5
        assertEquals(listOf(1, 2, 5), YiIoCtrl.parsePtzPresetsResp(presetResp, true))
    }

    @Test
    fun yiTimeUtilRoundTripsAcrossTimezones() {
        val zones = listOf("UTC", "Europe/Kyiv", "America/New_York", "Asia/Tokyo")
        val sampleMs = 1_766_750_400_000L // 2025-12-26 12:00:00 UTC
        for (tzId in zones) {
            val tz = TimeZone.getTimeZone(tzId)
            for (isUtc in listOf(true, false)) {
                val deviceMs = YiTimeUtil.localToDeviceMs(sampleMs, isUtc, tz)
                val backToLocal = YiTimeUtil.deviceToLocalMs(deviceMs, isUtc, tz)
                assertEquals("Roundtrip failed for $tzId isUtc=$isUtc", sampleMs, backToLocal)
            }
        }
    }

    @Test
    fun cloudErrorCodesTranslateAndMapResources() {
        assertTrue(YiCloudClient.explainErrorCode(20253).contains("Account not found"))
        assertTrue(YiCloudClient.explainErrorCode(20260).contains("Incorrect password"))
        assertTrue(YiCloudClient.explainErrorCode(30301).contains("another region"))
        assertTrue(YiCloudClient.explainErrorCode(40110).contains("not activated"))
        assertTrue(YiCloudClient.explainErrorCode(20244).contains("Too many"))
        assertTrue(YiCloudClient.explainErrorCode(99999, "20260").contains("99999"))

        assertEquals(R.string.err_account_not_found, YiCloudClient.errorResIdForCode(20253))
        assertEquals(R.string.err_wrong_password, YiCloudClient.errorResIdForCode(20260))
        assertEquals(R.string.err_wrong_region, YiCloudClient.errorResIdForCode(30301))
        assertEquals(R.string.err_account_not_activated, YiCloudClient.errorResIdForCode(40110))
        assertEquals(null, YiCloudClient.errorResIdForCode(99999))
    }

    @Test
    fun devicePinHashingAndPasswordResponseParsing() {
        val uid = "ABCD1234EFGH5678XYZ"
        assertEquals("", YiCrypto.hashDevicePin("", uid))
        val pinHash = YiCrypto.hashDevicePin("1234", uid)
        assertEquals(28, pinHash.length) // 20-byte HMAC-SHA1 in Base64 = 28 chars
        assertEquals(pinHash, YiCrypto.hashDevicePin("1234", uid))

        // Build encrypted password JSONObject {"code":20000,"data":{"password":"<hex>"}}
        val key = uid.substring(0, 16).toByteArray(Charsets.UTF_8)
        val plain = "freshPwd1234567"
        val encCipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        encCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val hex = encCipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        val jsonObj = JSONObject().apply {
            put("code", 20000)
            put("data", JSONObject().apply { put("password", hex) })
        }
        assertEquals(plain, YiCloudClient.parseDevicePasswordResponse(uid, jsonObj))

        val emptyPwdObj = JSONObject().apply {
            put("code", 20000)
            put("data", JSONObject().apply { put("password", "") })
        }
        assertEquals("888888", YiCloudClient.parseDevicePasswordResponse(uid, emptyPwdObj))

        val pinRequired = JSONObject().apply { put("code", YiCloudClient.CODE_PIN_REQUIRED) }
        var caughtCode = 0
        try {
            YiCloudClient.parseDevicePasswordResponse(uid, pinRequired)
        } catch (e: YiCloudException) {
            caughtCode = e.code
        }
        assertEquals(YiCloudClient.CODE_PIN_REQUIRED, caughtCode)
    }

    @Test
    fun appLanguageTagResolution() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.UKRAINIAN, AppLanguage.fromTag("uk"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.RUSSIAN, AppLanguage.fromTag("ru"))
    }

    @Test
    fun transportDetection() {
        assertEquals(P2pTransportType.TNP, P2pTransportType.detect("TNP-012345-ABCDE"))
        assertEquals(P2pTransportType.TUTK, P2pTransportType.detect("ABCD1234567890EFGH12"))
    }

    @Test
    fun adtsWriteAndParseRoundTrip() {
        val rawPayload = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55)
        val packet = ByteArray(7 + rawPayload.size)
        TalkbackEncoder.writeAdtsHeader(packet, packet.size, TalkbackEncoder.FREQ_IDX_16000, 1)
        System.arraycopy(rawPayload, 0, packet, 7, rawPayload.size)

        val parsed = AudioDecoder.parseAacPacket(packet)
        assertEquals(16000, parsed.sampleRate)
        assertEquals(1, parsed.channelCount)
        assertEquals(7, parsed.payloadOffset)
        assertEquals(rawPayload.size, parsed.payloadLength)
        assertArrayEquals(byteArrayOf(0x14, 0x08), parsed.audioSpecificConfig)
    }

    @Test
    fun mp4RecorderExtractsH264AndH265CsdFromAnnexB() {
        // H.264 Annex-B: SPS (0x67) + PPS (0x68) + IDR (0x65)
        val h264 = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, 0x1F,
            0x00, 0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x38, 0x80.toByte(),
            0x00, 0x00, 0x00, 0x01, 0x65, 0x88.toByte(), 0x84.toByte()
        )
        val csd264 = Mp4ClipRecorder.extractH264Csd(h264)
        assertNotNull(csd264)
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x67, 0x42, 0x00, 0x1F), csd264!!.sps)
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x00, 0x01, 0x68, 0xCE.toByte(), 0x38, 0x80.toByte()), csd264.pps)

        // H.265 Annex-B: VPS (nalType 32 -> 0x40), SPS (33 -> 0x42), PPS (34 -> 0x44), IDR (19 -> 0x26)
        val h265 = byteArrayOf(
            0x00, 0x00, 0x00, 0x01, 0x40, 0x01, 0x0C,
            0x00, 0x00, 0x00, 0x01, 0x42, 0x01, 0x01,
            0x00, 0x00, 0x00, 0x01, 0x44, 0x01, 0xC1.toByte(),
            0x00, 0x00, 0x00, 0x01, 0x26, 0x01, 0xAF.toByte()
        )
        val csd265 = Mp4ClipRecorder.extractH265Csd(h265)
        assertNotNull(csd265)
        assertEquals(21, csd265!!.size)
    }
}
