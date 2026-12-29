package com.bonux.yihome

import com.bonux.yihome.cloud.BindCheckState
import com.bonux.yihome.cloud.CameraAlertType
import com.bonux.yihome.cloud.P2pTransportType
import com.bonux.yihome.cloud.QrCodeGenerator
import com.bonux.yihome.cloud.RawWifiAp
import com.bonux.yihome.cloud.WifiScanAggregator
import com.bonux.yihome.cloud.YiCloudClient
import com.bonux.yihome.cloud.YiCloudException
import com.bonux.yihome.cloud.YiCrypto
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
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

    @Test
    fun pairingQrPayloadAndWifiXorObfuscation() {
        // Test zero-XOR edge case: first key char is '8', so password starting with '8' must keep '8'
        val ssid = "Home_2.4G_Дом"
        val pwd = "8MyPass!99"
        val encodedSsid = YiCrypto.encodeWifiFieldForQr(ssid, obfuscatePassword = false)
        assertEquals(ssid, String(Base64.getDecoder().decode(encodedSsid), Charsets.UTF_8))

        val encodedPwd = YiCrypto.encodeWifiFieldForQr(pwd, obfuscatePassword = true)
        val decodedPwd = String(Base64.getDecoder().decode(encodedPwd), Charsets.UTF_8)
        assertEquals('8', decodedPwd[0]) // '8' ^ '8' == 0 -> preserved as '8'
        assertEquals(('M'.code xor '9'.code).toChar(), decodedPwd[1])

        val pairingQr = YiCrypto.buildPairingQrPayload("BIND1234", ssid, pwd)
        assertEquals("b=BIND1234&s=$encodedSsid&p=$encodedPwd", pairingQr)

        val switchQr = YiCrypto.buildSwitchWifiQrPayload("SHOWDID999", ssid, pwd)
        assertEquals("t=1&s=$encodedSsid&p=$encodedPwd&d=SHOWDID999", switchQr)

        // Verify ZXing QR matrix generation works on JVM
        val matrix = QrCodeGenerator.encodeMatrix(pairingQr, sizePx = 128)
        assertEquals(128, matrix.size)
        assertEquals(128, matrix[0].size)
        assertTrue(matrix.any { row -> row.any { it } })
        assertTrue(matrix.any { row -> row.any { !it } })
    }

    @Test
    fun bindCheckResponseParsingAllStates() {
        fun makeResp(ret: Int, checkAfter: Int = 3, uid: String = "") = JSONObject().apply {
            put("code", 20000)
            put(
                "data",
                JSONObject().apply {
                    put("ret", ret)
                    put("check_after", checkAfter)
                    put("uid", uid)
                }
            )
        }

        val waiting = YiCloudClient.parseBindCheckResponse(makeResp(0, checkAfter = 5))
        assertEquals(BindCheckState.WAITING, waiting.state)
        assertEquals(5, waiting.checkAfterSec)

        val ok = YiCloudClient.parseBindCheckResponse(makeResp(1, uid = "NEW_UID_123"))
        assertEquals(BindCheckState.SUCCESS, ok.state)
        assertEquals("NEW_UID_123", ok.uid)

        assertEquals(BindCheckState.ALREADY_BOUND_OR_WRONG_REGION, YiCloudClient.parseBindCheckResponse(makeResp(-5)).state)
        assertEquals(BindCheckState.EXPIRED, YiCloudClient.parseBindCheckResponse(makeResp(-3)).state)
        assertEquals(BindCheckState.NOT_FOUND, YiCloudClient.parseBindCheckResponse(makeResp(-2)).state)
        assertEquals(BindCheckState.SERVER_ERROR, YiCloudClient.parseBindCheckResponse(makeResp(-1)).state)
    }

    @Test
    fun expandedDeviceInfoAndSettingBuilders() {
        // Test hwVer == 1 extended 256-byte DEVINFO_RESP layout
        val v2 = ByteArray(256)
        v2[0] = 6
        v2[1] = 3 // lossrate
        v2[2] = 1 // tfstat OK
        v2[8] = 1 // hardware_version = 1 (hardVersion2)
        v2[10] = 1 // day_night_mode Auto
        v2[12] = 1 // v2_alarm_mode (human detect ON)
        v2[13] = 1 // v2_ldc_mode ON
        v2[14] = 1 // isUtc = true
        v2[15] = 0 // alarm_sensitivity = High
        v2[17] = 75 // speaker volume
        v2[18] = 1 // v2_is_extend > 0
        v2[52] = 1 // record_mode = 24/7 Continuous
        v2[56] = 101 // v2_extend_mic_mode = Mic OFF
        v2[57] = 2 // baby crying ON
        v2[60] = 1 // safe_remove_sd supported
        v2[63] = 1 // wifi_switch supported
        v2[70] = 2 // abnormal sound ON

        val info = YiIoCtrl.parseDeviceInfoResp(v2, bigEndian = true, defaultIsUtc = true)
        assertNotNull(info)
        info!!
        assertTrue(info.isHumanDetectEnabled)
        assertTrue(info.isLdcEnabled)
        assertFalse(info.isMicEnabled)
        assertEquals(YiIoCtrl.SENSITIVITY_HIGH, info.alarmSensitivity)
        assertEquals(75, info.speakerVolume)
        assertTrue(info.isContinuousRecord)
        assertTrue(info.isBabyCryingEnabled)
        assertTrue(info.isAbnormalSoundEnabled)
        assertTrue(info.safeRemoveSdSupported)
        assertTrue(info.wifiSwitchSupported)
        assertEquals(3, info.lossRate)

        // Verify setting payload builders match Yi Home 7.0.5 exact constants
        assertEquals(100, YiByteOrder.readInt(YiIoCtrl.buildMicEnabled(true, true), 0, true))
        assertEquals(101, YiByteOrder.readInt(YiIoCtrl.buildMicEnabled(false, true), 0, true))
        assertEquals(2, YiByteOrder.readInt(YiIoCtrl.buildTwoStateFeature(true, true), 0, true))
        assertEquals(1, YiByteOrder.readInt(YiIoCtrl.buildTwoStateFeature(false, true), 0, true))
        assertEquals(1, YiByteOrder.readInt(YiIoCtrl.buildRecordMode(YiIoCtrl.RECORD_MODE_CONTINUOUS, true), 0, true))
        assertEquals(0, YiByteOrder.readInt(YiIoCtrl.buildRecordMode(YiIoCtrl.RECORD_MODE_EVENT, true), 0, true))
        assertEquals(2, YiByteOrder.readInt(YiIoCtrl.buildAlarmSensitivity(YiIoCtrl.SENSITIVITY_LOW, true), 0, true))
    }

    @Test
    fun cloudAndP2pAlertsAndSharesParsing() {
        val alertJson = JSONObject().apply {
            put("code", 20000)
            put(
                "data",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("id", "a1")
                            put("uid", "CAM1")
                            put("time", 1_766_750_400L)
                            put("type", 4)
                            put("play_time", 12)
                        }
                    )
                    put(
                        JSONObject().apply {
                            put("id", "a2")
                            put("uid", "CAM2")
                            put("time", 1_766_750_500L)
                            put("type", 1)
                        }
                    )
                }
            )
        }
        val filtered = YiCloudClient.parseAlertListResponse(alertJson, filterUid = "CAM1")
        assertEquals(1, filtered.size)
        assertEquals(CameraAlertType.HUMAN, filtered[0].type)
        assertEquals(1_766_750_400_000L, filtered[0].timestampMs)

        // P2P alert events (23559): count (4B) + 12B per event (category, startSec, duration)
        val p2pBuf = ByteArray(4 + 12)
        System.arraycopy(YiByteOrder.intToBytes(1, true), 0, p2pBuf, 0, 4)
        System.arraycopy(YiByteOrder.intToBytes(3, true), 0, p2pBuf, 4, 4) // baby crying
        System.arraycopy(YiByteOrder.intToBytes(1_766_760_000, true), 0, p2pBuf, 8, 4)
        System.arraycopy(YiByteOrder.intToBytes(15, true), 0, p2pBuf, 12, 4)
        val p2pAlerts = YiIoCtrl.parseTnpAlertEventsResp(p2pBuf, "CAM1", bigEndian = true)
        assertEquals(1, p2pAlerts.size)
        assertEquals(CameraAlertType.BABY_CRYING, p2pAlerts[0].type)
        assertTrue(p2pAlerts[0].fromP2p)

        // Shares parsing (skips cancelled state 3, filters by uid)
        val shareJson = JSONObject().apply {
            put("code", 20000)
            put(
                "data",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("shareId", 101)
                            put("sharedToEmail", "family@example.com")
                            put("sharedState", 2)
                            put(
                                "shareDevices",
                                JSONArray().apply {
                                    put(JSONObject().apply { put("uid", "CAM1"); put("shareRight", 7) })
                                }
                            )
                        }
                    )
                    put(
                        JSONObject().apply {
                            put("shareId", 102)
                            put("sharedToEmail", "cancelled@example.com")
                            put("sharedState", 3)
                            put(
                                "shareDevices",
                                JSONArray().apply {
                                    put(JSONObject().apply { put("uid", "CAM1"); put("shareRight", 1) })
                                }
                            )
                        }
                    )
                }
            )
        }
        val shares = YiCloudClient.parseShareListResponse(shareJson, filterUid = "CAM1", isIncoming = false)
        assertEquals(1, shares.size)
        assertEquals("family@example.com", shares[0].email)
        assertEquals(7, shares[0].shareRight)
    }

    @Test
    fun wifiScanAggregatorDeduplicatesAndPrioritizes24Ghz() {
        val raw = listOf(
            RawWifiAp("", 2437, -40, "[WPA2-PSK]"), // hidden -> skipped
            RawWifiAp("Fast5G", 5180, -35, "[WPA2-PSK-CCMP]"),
            RawWifiAp("Neighbor24", 2412, -70, "[ESS]"),
            RawWifiAp("MyHome", 5220, -45, "[WPA2-PSK-CCMP]"),
            RawWifiAp("MyHome", 2462, -55, "[WPA2-PSK-CCMP]"), // dual-band merged
            RawWifiAp("Strong24", 2437, -48, "[WPA2-PSK-CCMP]")
        )
        val result = WifiScanAggregator.aggregate(raw, currentSsid = "MyHome")
        assertEquals(4, result.size)
        // Current 2.4 GHz network first, then strongest 2.4 GHz, then weaker 2.4 GHz, then 5 GHz-only last
        assertEquals("MyHome", result[0].ssid)
        assertTrue(result[0].isCurrent)
        assertTrue(result[0].has24Ghz && result[0].has5Ghz)
        assertFalse(result[0].is5GhzOnly)
        assertEquals(-45, result[0].rssiDbm)

        assertEquals("Strong24", result[1].ssid)
        assertEquals("Neighbor24", result[2].ssid)
        assertFalse(result[2].isSecured)

        assertEquals("Fast5G", result[3].ssid)
        assertTrue(result[3].is5GhzOnly)
    }
}
