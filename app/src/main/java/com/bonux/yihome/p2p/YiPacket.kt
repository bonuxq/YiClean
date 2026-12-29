package com.bonux.yihome.p2p

import com.bonux.yihome.cloud.CameraAlertEvent
import com.bonux.yihome.cloud.CameraAlertType
import com.bonux.yihome.cloud.CameraDeviceInfo
import com.bonux.yihome.cloud.YiCloudClient
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

object YiByteOrder {
    fun readShort(buf: ByteArray, offset: Int, bigEndian: Boolean): Short {
        return if (bigEndian) {
            (((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)).toShort()
        } else {
            (((buf[offset + 1].toInt() and 0xFF) shl 8) or (buf[offset].toInt() and 0xFF)).toShort()
        }
    }

    fun readInt(buf: ByteArray, offset: Int, bigEndian: Boolean): Int {
        return if (bigEndian) {
            ((buf[offset].toInt() and 0xFF) shl 24) or
                ((buf[offset + 1].toInt() and 0xFF) shl 16) or
                ((buf[offset + 2].toInt() and 0xFF) shl 8) or
                (buf[offset + 3].toInt() and 0xFF)
        } else {
            ((buf[offset + 3].toInt() and 0xFF) shl 24) or
                ((buf[offset + 2].toInt() and 0xFF) shl 16) or
                ((buf[offset + 1].toInt() and 0xFF) shl 8) or
                (buf[offset].toInt() and 0xFF)
        }
    }

    fun shortToBytes(value: Short, bigEndian: Boolean): ByteArray {
        val v = value.toInt()
        return if (bigEndian) {
            byteArrayOf(((v ushr 8) and 0xFF).toByte(), (v and 0xFF).toByte())
        } else {
            byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte())
        }
    }

    fun intToBytes(value: Int, bigEndian: Boolean): ByteArray {
        return if (bigEndian) {
            byteArrayOf(
                ((value ushr 24) and 0xFF).toByte(),
                ((value ushr 16) and 0xFF).toByte(),
                ((value ushr 8) and 0xFF).toByte(),
                (value and 0xFF).toByte()
            )
        } else {
            byteArrayOf(
                (value and 0xFF).toByte(),
                ((value ushr 8) and 0xFF).toByte(),
                ((value ushr 16) and 0xFF).toByte(),
                ((value ushr 24) and 0xFF).toByte()
            )
        }
    }
}

/**
 * Matches official mq.i (DateUtil.kt) a() / b():
 * Camera STimeDay fields are stored in UTC (when isUtc == true, i.e., international cameras)
 * or GMT+8 (China), while STimeDay.toRawLocalMillis() builds a Calendar in TimeZone.getDefault().
 */
object YiTimeUtil {
    fun deviceToLocalMs(devicePseudoLocalMs: Long, isUtc: Boolean, tz: TimeZone = TimeZone.getDefault()): Long {
        val deviceOffsetHours = if (isUtc) 0 else 8
        val cal = Calendar.getInstance(tz).apply { timeInMillis = devicePseudoLocalMs }
        val localOffsetMs = cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET)
        return devicePseudoLocalMs + localOffsetMs - deviceOffsetHours * 3_600_000L
    }

    fun localToDeviceMs(localMs: Long, isUtc: Boolean, tz: TimeZone = TimeZone.getDefault()): Long {
        val deviceOffsetHours = if (isUtc) 0 else 8
        val cal = Calendar.getInstance(tz).apply { timeInMillis = localMs }
        val localOffsetMs = cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET)
        return localMs - localOffsetMs + deviceOffsetHours * 3_600_000L
    }
}

enum class PtzDirection(val code: Int) {
    UP(1),
    DOWN(2),
    LEFT(3),
    RIGHT(4),
    LEFT_UP(5),
    LEFT_DOWN(6),
    RIGHT_UP(7),
    RIGHT_DOWN(8)
}

object YiIoCtrl {
    // Video / Audio / Playback
    const val IOTYPE_USER_IPCAM_START = 511
    const val IOTYPE_USER_IPCAM_START2 = 8190
    const val IOTYPE_USER_IPCAM_STOP = 767
    const val IOTYPE_USER_IPCAM_AUDIOSTART = 768
    const val IOTYPE_USER_IPCAM_AUDIOSTOP = 769
    const val IOTYPE_USER_IPCAM_SPEAKERSTART = 848
    const val IOTYPE_USER_IPCAM_SPEAKERSTOP = 849
    const val IOTYPE_USER_IPCAM_LISTEVENT_REQ = 792
    const val IOTYPE_USER_IPCAM_LISTEVENT_RESP = 793
    const val IOTYPE_USER_IPCAM_RECORD_PLAYCONTROL = 794
    const val IOTYPE_USER_IPCAM_RECORD_PLAYCONTROL2 = 12718
    const val IOTYPE_USER_IPCAM_DEVINFO_REQ = 816
    const val IOTYPE_USER_IPCAM_DEVINFO_RESP = 817
    const val IOTYPE_USER_IPCAM_SET_RESOLUTION = 4881
    const val IOTYPE_USER_IPCAM_SET_RESOLUTION_RESP = 4882
    const val IOTYPE_USER_IPCAM_SET_RECORD_SPEED = 4919
    const val IOTYPE_USER_IPCAM_SET_RECORD_SPEED_RESP = 4920
    const val IOTYPE_GET_SD_INDEX_REQ = 5136
    const val IOTYPE_GET_SD_INDEX_RESP = 5137
    const val IOTYPE_GET_SD_FILE_REQ = 5138
    const val IOTYPE_GET_SD_FILE_RESP = 5139
    const val IOTYPE_USER_IPCAM_TNP_START_REALTIME = 9029
    const val IOTYPE_USER_IPCAM_TNP_START_RECORD = 9030
    const val IOTYPE_USER_IPCAM_TNP_EVENT_LIST_REQ = 9031
    const val IOTYPE_USER_IPCAM_TNP_EVENT_LIST_RESP = 9032
    const val IOTYPE_USER_IPCAM_TNP_KICK_RESP = 9033
    const val IOTYPE_UPDATE_NONCE_REQ = 65280

    // Settings & Alerts
    const val IOTYPE_USER_IPCAM_SET_ALARM_REQ = 4656
    const val IOTYPE_USER_IPCAM_SET_ALARM_RESP = 4657
    const val IOTYPE_USER_IPCAM_CLOSE_CAMERA_REQ = 4868
    const val IOTYPE_USER_IPCAM_CLOSE_CAMERA_RESP = 4876
    const val IOTYPE_USER_IPCAM_CLOSE_LIGHT_REQ = 4869
    const val IOTYPE_USER_IPCAM_CLOSE_LIGHT_RESP = 4877
    const val IOTYPE_USER_IPCAM_REBOOT_PHONE_REQ = 4873
    const val IOTYPE_USER_IPCAM_SET_RECORD_MODE = 4874
    const val IOTYPE_USER_IPCAM_SET_RECORD_MODE_RESP = 4875
    const val IOTYPE_USER_IPCAM_SET_TF_FORMAT = 4885
    const val IOTYPE_USER_IPCAM_SET_TF_FORMAT_RESP = 4886
    const val IOTYPE_USER_IPCAM_SET_MIRROR_FLIP = 4895
    const val IOTYPE_USER_IPCAM_SET_MIRROR_FLIP_RESP = 4896
    const val IOTYPE_USER_IPCAM_SET_DAYNIGHT_MODE = 4897
    const val IOTYPE_USER_IPCAM_SET_DAYNIGHT_MODE_RESP = 4898
    const val IOTYPE_USER_IPCAM_SET_ALARM_MODE = 4909
    const val IOTYPE_USER_IPCAM_SET_ALARM_MODE_RESP = 4910
    const val IOTYPE_USER_IPCAM_SET_LDC = 4911
    const val IOTYPE_USER_IPCAM_SET_LDC_RESP = 4912
    const val IOTYPE_USER_IPCAM_SET_SPEAKER_VOLUME = 4915
    const val IOTYPE_USER_IPCAM_SET_SPEAKER_VOLUME_RESP = 4916
    const val IOTYPE_USER_IPCAM_SET_ALARM_SENSITIVITY = 4917
    const val IOTYPE_USER_IPCAM_SET_ALARM_SENSITIVITY_RESP = 4918
    const val IOTYPE_USER_IPCAM_SET_MIC_VOLUME = 4923
    const val IOTYPE_USER_IPCAM_SET_MIC_VOLUME_RESP = 4924
    const val IOTYPE_USER_IPCAM_SET_TF_UMOUNT = 4925
    const val IOTYPE_USER_IPCAM_SET_TF_UMOUNT_RESP = 4926
    const val IOTYPE_USER_IPCAM_SET_BABY_CRYING_MODE = 4927
    const val IOTYPE_USER_IPCAM_SET_BABY_CRYING_MODE_RESP = 4928
    const val IOTYPE_USER_IPCAM_SET_WIFI_SWITCH = 4945
    const val IOTYPE_USER_IPCAM_SET_WIFI_SWITCH_RESP = 4946
    const val IOTYPE_USER_IPCAM_SET_ALARM_RING = 4955
    const val IOTYPE_USER_IPCAM_SET_ALARM_RING_RESP = 4956
    const val IOTYPE_USER_IPCAM_SET_ABNORMAL_SOUND = 4971
    const val IOTYPE_USER_IPCAM_SET_ABNORMAL_SOUND_RESP = 4972
    const val IOTYPE_USER_IPCAM_GET_DAY_EVENT_LIST_REQ = 23556
    const val IOTYPE_USER_IPCAM_GET_DAY_EVENT_LIST_RESP = 23557
    const val IOTYPE_USER_IPCAM_GET_ALARM_EVENT_LIST_REQ = 23558
    const val IOTYPE_USER_IPCAM_GET_ALARM_EVENT_LIST_RESP = 23559

    // Official value constants verified from Yi Home 7.0.5
    const val RECORD_MODE_EVENT = 0
    const val RECORD_MODE_CONTINUOUS = 1
    const val RECORD_MODE_SMART = 2

    const val SENSITIVITY_HIGH = 0
    const val SENSITIVITY_MEDIUM = 1
    const val SENSITIVITY_LOW = 2

    const val MIC_MODE_ON = 100
    const val MIC_MODE_OFF = 101

    const val WIFI_SWITCH_CANCEL = 1
    const val WIFI_SWITCH_START = 2

    // PTZ
    const val IOTYPE_USER_PTZ_PRESET_ADD_REQ = 16384
    const val IOTYPE_USER_PTZ_PRESET_ADD_RESP = 16385
    const val IOTYPE_USER_PTZ_PRESET_DEL_REQ = 16386
    const val IOTYPE_USER_PTZ_PRESET_DEL_RESP = 16387
    const val IOTYPE_USER_PTZ_PRESET_CALL = 16390
    const val IOTYPE_USER_PTZ_SET_MOTION_TRACK_REQ = 16395
    const val IOTYPE_USER_PTZ_SET_MOTION_TRACK_RESP = 16396
    const val IOTYPE_USER_PTZ_DIRECTION_CTRL = 16402
    const val IOTYPE_USER_PTZ_CTRL_STOP = 16403
    const val IOTYPE_USER_PTZ_HOME = 16404
    const val IOTYPE_USER_PTZ_JUMP_TO_POINT = 16405

    const val RESOLUTION_AUTO = 0
    const val RESOLUTION_SD = 1
    const val RESOLUTION_HD = 2

    fun buildTnpStartRealtime(useCount: Byte, resolution: Int): ByteArray =
        byteArrayOf(useCount, resolution.toByte(), 1, 0)

    fun buildTnpStartRecord(
        useCount: Byte,
        resolution: Int,
        deviceClockMillis: Long,
        bigEndian: Boolean
    ): ByteArray {
        val out = ByteArray(12)
        out[0] = useCount
        out[1] = resolution.toByte()
        out[2] = 1
        out[3] = 0
        val timeBytes = STimeDay.fromRawMillis(deviceClockMillis).toBytes(bigEndian)
        System.arraycopy(timeBytes, 0, out, 4, 8)
        return out
    }

    fun buildSetResolution(resolution: Int, useCount: Byte, bigEndian: Boolean): ByteArray {
        val out = ByteArray(8)
        System.arraycopy(YiByteOrder.intToBytes(resolution, bigEndian), 0, out, 0, 4)
        System.arraycopy(YiByteOrder.intToBytes(useCount.toInt() and 0xFF, bigEndian), 0, out, 4, 4)
        return out
    }

    fun buildSetPlaySpeed(speed: Int, useCount: Byte, bigEndian: Boolean): ByteArray {
        val out = ByteArray(8)
        System.arraycopy(YiByteOrder.intToBytes(speed, bigEndian), 0, out, 0, 4)
        System.arraycopy(YiByteOrder.intToBytes(useCount.toInt() and 0xFF, bigEndian), 0, out, 4, 4)
        return out
    }

    fun buildTnpEpochRangeReq(startSec: Int, endSec: Int, bigEndian: Boolean): ByteArray {
        val out = ByteArray(12)
        System.arraycopy(YiByteOrder.intToBytes(0, bigEndian), 0, out, 0, 4)
        System.arraycopy(YiByteOrder.intToBytes(startSec, bigEndian), 0, out, 4, 4)
        System.arraycopy(YiByteOrder.intToBytes(endSec, bigEndian), 0, out, 8, 4)
        return out
    }

    fun buildEventListReq(
        startMillisUtc: Long,
        endMillisUtc: Long,
        bigEndian: Boolean,
        isUtc: Boolean = true
    ): ByteArray {
        val out = ByteArray(24)
        val tz = TimeZone.getTimeZone(if (isUtc) "GMT" else "GMT+08:00")
        val calStart = Calendar.getInstance(tz).apply { timeInMillis = startMillisUtc }
        val calEnd = Calendar.getInstance(tz).apply { timeInMillis = endMillisUtc }
        val startBytes = STimeDay.encode(
            calStart.get(Calendar.YEAR),
            calStart.get(Calendar.MONTH) + 1,
            calStart.get(Calendar.DAY_OF_MONTH),
            calStart.get(Calendar.DAY_OF_WEEK),
            calStart.get(Calendar.HOUR_OF_DAY),
            calStart.get(Calendar.MINUTE),
            calStart.get(Calendar.SECOND),
            bigEndian
        )
        val endBytes = STimeDay.encode(
            calEnd.get(Calendar.YEAR),
            calEnd.get(Calendar.MONTH) + 1,
            calEnd.get(Calendar.DAY_OF_MONTH),
            calEnd.get(Calendar.DAY_OF_WEEK),
            calEnd.get(Calendar.HOUR_OF_DAY),
            calEnd.get(Calendar.MINUTE),
            calEnd.get(Calendar.SECOND),
            bigEndian
        )
        System.arraycopy(YiByteOrder.intToBytes(0, bigEndian), 0, out, 0, 4)
        System.arraycopy(startBytes, 0, out, 4, 8)
        System.arraycopy(endBytes, 0, out, 12, 8)
        out[20] = 0
        out[21] = 0
        return out
    }

    fun buildPlayRecordControl(
        command: Int,
        deviceClockMillis: Long?,
        useCount: Byte,
        bigEndian: Boolean
    ): ByteArray {
        val out = ByteArray(24)
        System.arraycopy(YiByteOrder.intToBytes(0, bigEndian), 0, out, 0, 4)
        System.arraycopy(YiByteOrder.intToBytes(command, bigEndian), 0, out, 4, 4)
        System.arraycopy(YiByteOrder.intToBytes(0, bigEndian), 0, out, 8, 4)
        if (deviceClockMillis != null) {
            val timeBytes = STimeDay.fromRawMillis(deviceClockMillis).toBytes(bigEndian)
            System.arraycopy(timeBytes, 0, out, 12, 8)
        }
        out[20] = useCount
        return out
    }

    fun buildPtzDirection(direction: PtzDirection, speed: Int = 0, bigEndian: Boolean): ByteArray {
        val out = ByteArray(8)
        System.arraycopy(YiByteOrder.intToBytes(direction.code, bigEndian), 0, out, 0, 4)
        System.arraycopy(YiByteOrder.intToBytes(speed, bigEndian), 0, out, 4, 4)
        return out
    }

    fun buildDayNightMode(mode: Int, bigEndian: Boolean): ByteArray {
        val out = ByteArray(32)
        System.arraycopy(YiByteOrder.intToBytes(mode, bigEndian), 0, out, 0, 4)
        return out
    }

    fun buildRecordMode(mode: Int, bigEndian: Boolean): ByteArray =
        YiByteOrder.intToBytes(mode.coerceIn(0, 2), bigEndian)

    fun buildMicEnabled(enabled: Boolean, bigEndian: Boolean): ByteArray =
        YiByteOrder.intToBytes(if (enabled) MIC_MODE_ON else MIC_MODE_OFF, bigEndian)

    fun buildTwoStateFeature(enabled: Boolean, bigEndian: Boolean): ByteArray =
        YiByteOrder.intToBytes(if (enabled) 2 else 1, bigEndian)

    fun buildAlarmSensitivity(level: Int, bigEndian: Boolean): ByteArray =
        YiByteOrder.intToBytes(level.coerceIn(0, 2), bigEndian)

    fun parseTnpAlertEventsResp(data: ByteArray, uid: String, bigEndian: Boolean): List<CameraAlertEvent> {
        if (data.size < 4) return emptyList()
        val count = YiByteOrder.readInt(data, 0, bigEndian)
        if (count <= 0 || data.size < 4 + count * 12) return emptyList()
        val out = ArrayList<CameraAlertEvent>(count)
        for (i in 0 until count) {
            val off = 4 + i * 12
            val category = YiByteOrder.readInt(data, off, bigEndian)
            val startSec = YiByteOrder.readInt(data, off + 4, bigEndian)
            val duration = YiByteOrder.readInt(data, off + 8, bigEndian)
            if (startSec > 1_400_000_000) {
                val tsMs = startSec.toLong() * 1000L
                out.add(
                    CameraAlertEvent(
                        id = "p2p_${uid}_${startSec}_$category",
                        uid = uid,
                        timestampMs = tsMs,
                        durationSec = duration.coerceAtLeast(0),
                        type = YiCloudClient.mapCloudAlertType(category, 0),
                        rawType = category,
                        description = "",
                        fromP2p = true
                    )
                )
            }
        }
        return out.sortedByDescending { it.timestampMs }
    }

    fun parseTnpEventListResp(data: ByteArray, bigEndian: Boolean, isUtc: Boolean): List<SdRecordSegment> {
        if (data.size < 12) return emptyList()
        val count = YiByteOrder.readShort(data, 0, bigEndian).toInt() and 0xFFFF
        if (count == 0 || data.size < 12 + count * 12) return emptyList()
        val list = ArrayList<SdRecordSegment>(count)
        for (i in 0 until count) {
            val off = 12 + i * 12
            val start = STimeDay.parse(data, off, bigEndian)
            val durationSec = YiByteOrder.readInt(data, off + 8, bigEndian)
            if (durationSec > 0 && start.year in 2015..2099) {
                val rawDeviceMs = start.toRawLocalMillis()
                val localDisplayMs = YiTimeUtil.deviceToLocalMs(rawDeviceMs, isUtc)
                list.add(
                    SdRecordSegment(
                        startTimeMs = localDisplayMs,
                        deviceClockMs = rawDeviceMs,
                        durationSec = durationSec
                    )
                )
            }
        }
        return list
    }

    fun parseTnpSdIndexResp(data: ByteArray, bigEndian: Boolean): List<Long> {
        if (data.size < 4) return emptyList()
        val count = YiByteOrder.readInt(data, 0, bigEndian)
        if (count <= 0 || data.size < 4 + count * 12) return emptyList()
        val days = ArrayList<Long>(count)
        for (i in 0 until count) {
            val off = 4 + i * 12
            val startSec = YiByteOrder.readInt(data, off + 4, bigEndian)
            if (startSec > 0) {
                days.add(startSec.toLong() * 1000L)
            }
        }
        return days
    }

    fun parseTutkEventListResp(
        data: ByteArray,
        bigEndian: Boolean,
        isUtc: Boolean
    ): Pair<List<SdRecordSegment>, Boolean> {
        if (data.size < 12) return emptyList<SdRecordSegment>() to true
        val total = YiByteOrder.readInt(data, 4, bigEndian)
        val endFlag = data[9].toInt() == 1
        val count = data[10].toInt() and 0xFF
        if (total == 0 || count == 0) return emptyList<SdRecordSegment>() to true
        val list = ArrayList<SdRecordSegment>(count)
        for (i in 1..count) {
            val off = i * 12
            if (off + 12 > data.size) break
            val start = STimeDay.parse(data, off, bigEndian)
            val durationSec = YiByteOrder.readShort(data, off + 10, bigEndian).toInt() and 0xFFFF
            if (durationSec > 0 && start.year in 2015..2099) {
                val rawDeviceMs = start.toRawLocalMillis()
                val localDisplayMs = YiTimeUtil.deviceToLocalMs(rawDeviceMs, isUtc)
                list.add(
                    SdRecordSegment(
                        startTimeMs = localDisplayMs,
                        deviceClockMs = rawDeviceMs,
                        durationSec = durationSec
                    )
                )
            }
        }
        return list to endFlag
    }

    fun parsePtzPresetsResp(data: ByteArray, bigEndian: Boolean): List<Int> {
        if (data.size < 8) return emptyList()
        val count = data[4].toInt() and 0xFF
        val result = ArrayList<Int>(count)
        for (i in 8 until data.size) {
            val idx = data[i].toInt() and 0xFF
            if (idx != 0 && result.size < count) {
                result.add(idx)
            }
        }
        return result
    }

    fun parseDeviceInfoResp(data: ByteArray, bigEndian: Boolean, defaultIsUtc: Boolean): CameraDeviceInfo? {
        if (data.size < 55) return null
        val ifaceVer = data[0].toInt() and 0xFF
        val lossRate = data[1].toInt() and 0xFF
        val tfStat = data[2].toInt() and 0xFF
        val internetLossRate = data[3].toInt() and 0xFF
        val hwVer = data[8].toInt() and 0xFF
        val total = YiByteOrder.readInt(data, 40, bigEndian)
        val free = YiByteOrder.readInt(data, 44, bigEndian)
        val closeCam = data[48].toInt() == 1
        val closeLight = data[49].toInt() == 1
        val recordMode = data[52].toInt() and 0xFF
        val reverseMode = data[54].toInt() == 1

        val isUtcRaw: Int
        val dayNight: Int
        val speakerVol: Int
        var ldcMode = 0
        var micMode = 0
        var alarmSensitivity = 1
        var humanDetectMode = 0
        var alarmState = -1
        var babyCryingMode = 0
        var abnormalSoundMode = 0
        var alarmRingMode = 0
        var safeRemoveSdSupported = false
        var wifiSwitchSupported = false
        var batteryPercent = 0
        var chargerPlugin = false
        var signalQuality = 0

        if (hwVer == 1) {
            dayNight = data[10].toInt() and 0xFF
            humanDetectMode = data[12].toInt() and 0xFF
            ldcMode = data[13].toInt() and 0xFF
            isUtcRaw = data[14].toInt() and 0xFF
            alarmSensitivity = data[15].toInt() and 0xFF
            speakerVol = data[17].toInt() and 0xFF
            val isExtend = data[18].toInt()
            if (isExtend > 0 && data.size >= 256) {
                micMode = data[56].toInt() and 0xFF
                babyCryingMode = data[57].toInt() and 0xFF
                safeRemoveSdSupported = (data[60].toInt() and 0xFF) > 0
                wifiSwitchSupported = (data[63].toInt() and 0xFF) > 0
                abnormalSoundMode = data[70].toInt() and 0xFF
            }
        } else {
            isUtcRaw = data[9].toInt() and 0xFF
            dayNight = data[10].toInt() and 0xFF
            alarmSensitivity = data[11].toInt() and 0xFF
            ldcMode = data[14].toInt() and 0xFF
            babyCryingMode = data[15].toInt() and 0xFF
            micMode = data[16].toInt() and 0xFF
            alarmRingMode = data[23].toInt() and 0xFF
            speakerVol = 0
        }

        // Matches official P2PPlayer.b0: hwVer==0 && ifaceVer<4 uses non-UTC clock
        val isUtc = if (isUtcRaw == 1 && !(hwVer == 0 && ifaceVer < 4)) {
            true
        } else if (isUtcRaw == 0 && hwVer == 0 && ifaceVer < 4) {
            false
        } else if (isUtcRaw == 0) {
            false
        } else {
            defaultIsUtc
        }

        val presets = mutableListOf<Int>()
        var motionTrack = false
        var hasPtz = false
        if (hwVer != 1 && data.size >= 88) {
            val pCount = (data[56].toInt() and 0xFF).coerceAtMost(8)
            for (i in 60 until 68) {
                val p = data[i].toInt() and 0xFF
                if (p != 0 && presets.size < pCount) presets.add(p)
            }
            motionTrack = data[68].toInt() == 1
            hasPtz = pCount > 0 || data[68].toInt() != 0 || data[69].toInt() != 0
        }
        if (hwVer != 1 && data.size >= 91) {
            abnormalSoundMode = data[88].toInt() and 0xFF
            humanDetectMode = data[90].toInt() and 0xFF
        }
        if (hwVer == 252 || hwVer == 253) {
            if (data.size >= 94) {
                val doubleBip = data[92].toInt() and 0xFF
                if (alarmRingMode == 0 && doubleBip > 0) {
                    alarmRingMode = if (doubleBip == 1) 2 else 1
                }
                alarmState = data[93].toInt() and 0xFF
            }
        } else if (hwVer != 1 && data.size >= 109) {
            chargerPlugin = data[91].toInt() == 1
            batteryPercent = (data[92].toInt() and 0xFF).coerceIn(0, 100)
            signalQuality = (data[94].toInt() and 0xFF).coerceIn(0, 100)
        }

        return CameraDeviceInfo(
            interfaceVersion = ifaceVer,
            hardwareVersion = hwVer,
            isUtc = isUtc,
            tfStatus = tfStat,
            sdTotalMb = total,
            sdFreeMb = free,
            cameraOff = closeCam,
            ledOff = closeLight,
            flipped = reverseMode,
            dayNightMode = if (dayNight in 1..3) dayNight else 1,
            speakerVolume = speakerVol,
            recordMode = recordMode,
            presets = presets,
            motionTracking = motionTrack,
            hasPtzSection = hasPtz,
            ldcMode = ldcMode,
            micMode = micMode,
            alarmSensitivity = if (alarmSensitivity in 0..2) alarmSensitivity else 1,
            humanDetectMode = humanDetectMode,
            alarmState = alarmState,
            babyCryingMode = babyCryingMode,
            abnormalSoundMode = abnormalSoundMode,
            alarmRingMode = alarmRingMode,
            safeRemoveSdSupported = safeRemoveSdSupported,
            wifiSwitchSupported = wifiSwitchSupported,
            lossRate = lossRate,
            internetLossRate = internetLossRate,
            batteryPercent = batteryPercent,
            chargerPlugin = chargerPlugin,
            signalQuality = signalQuality
        )
    }
}

data class STimeDay(
    val year: Int,
    val month: Int,
    val day: Int,
    val wday: Int,
    val hour: Int,
    val minute: Int,
    val second: Int
) {
    fun toRawLocalMillis(): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.set(Calendar.MILLISECOND, 0)
        cal.set(year, (month - 1).coerceIn(0, 11), day, hour, minute, second)
        return cal.timeInMillis
    }

    fun toBytes(bigEndian: Boolean): ByteArray =
        encode(year, month, day, wday, hour, minute, second, bigEndian)

    companion object {
        fun encode(
            year: Int,
            month: Int,
            day: Int,
            wday: Int,
            hour: Int,
            minute: Int,
            second: Int,
            bigEndian: Boolean
        ): ByteArray {
            val out = byteArrayOf(
                0, 0,
                month.toByte(),
                day.toByte(),
                wday.toByte(),
                hour.toByte(),
                minute.toByte(),
                second.toByte()
            )
            System.arraycopy(YiByteOrder.shortToBytes(year.toShort(), bigEndian), 0, out, 0, 2)
            return out
        }

        fun parse(buf: ByteArray, offset: Int, bigEndian: Boolean): STimeDay = STimeDay(
            year = YiByteOrder.readShort(buf, offset, bigEndian).toInt() and 0xFFFF,
            month = buf[offset + 2].toInt() and 0xFF,
            day = buf[offset + 3].toInt() and 0xFF,
            wday = buf[offset + 4].toInt() and 0xFF,
            hour = buf[offset + 5].toInt() and 0xFF,
            minute = buf[offset + 6].toInt() and 0xFF,
            second = buf[offset + 7].toInt() and 0xFF
        )

        fun fromRawMillis(millis: Long): STimeDay {
            val cal = GregorianCalendar(TimeZone.getDefault()).apply { timeInMillis = millis }
            return STimeDay(
                year = cal.get(Calendar.YEAR),
                month = cal.get(Calendar.MONTH) + 1,
                day = cal.get(Calendar.DAY_OF_MONTH),
                wday = cal.get(Calendar.DAY_OF_WEEK),
                hour = cal.get(Calendar.HOUR_OF_DAY),
                minute = cal.get(Calendar.MINUTE),
                second = cal.get(Calendar.SECOND)
            )
        }
    }
}

data class SdRecordSegment(
    val startTimeMs: Long,
    val deviceClockMs: Long = startTimeMs,
    val durationSec: Int
) {
    val endTimeMs: Long get() = startTimeMs + durationSec * 1000L
}

data class TnpHead(
    val version: Byte,
    val ioType: Byte,
    val abilityRet: Byte,
    val dataSize: Int
) {
    fun toBytes(bigEndian: Boolean): ByteArray {
        val out = ByteArray(LEN)
        out[0] = version
        out[1] = ioType
        out[2] = abilityRet
        out[3] = 0
        System.arraycopy(YiByteOrder.intToBytes(dataSize, bigEndian), 0, out, 4, 4)
        return out
    }

    companion object {
        const val LEN = 8
        const val IO_TYPE_VIDEO: Byte = 1
        const val IO_TYPE_AUDIO: Byte = 2
        const val IO_TYPE_COMMAND: Byte = 3

        fun parse(buf: ByteArray, bigEndian: Boolean): TnpHead = TnpHead(
            version = buf[0],
            ioType = buf[1],
            abilityRet = buf[2],
            dataSize = YiByteOrder.readInt(buf, 4, bigEndian)
        )
    }
}

data class TnpIoCtrlHead(
    val commandType: Int,
    val commandNumber: Short,
    val exHeaderSize: Short,
    val dataSize: Short,
    val authResult: Int = -1
) {
    companion object {
        const val LEN = 40

        fun buildSendHeader(
            commandType: Int,
            commandNumber: Short,
            payloadSize: Int,
            authUserOrNonce: String,
            authPassword: String,
            bigEndian: Boolean
        ): ByteArray {
            val out = ByteArray(LEN)
            System.arraycopy(YiByteOrder.shortToBytes(commandType.toShort(), bigEndian), 0, out, 0, 2)
            System.arraycopy(YiByteOrder.shortToBytes(commandNumber, bigEndian), 0, out, 2, 2)
            System.arraycopy(YiByteOrder.shortToBytes(0, bigEndian), 0, out, 4, 2)
            System.arraycopy(YiByteOrder.shortToBytes(payloadSize.toShort(), bigEndian), 0, out, 6, 2)
            if (authUserOrNonce.isNotEmpty() && authPassword.isNotEmpty()) {
                val authBytes = "$authUserOrNonce,$authPassword".toByteArray(StandardCharsets.US_ASCII)
                val copyLen = minOf(authBytes.size, 32)
                System.arraycopy(authBytes, 0, out, 8, copyLen)
            }
            return out
        }

        fun parse(buf: ByteArray, bigEndian: Boolean): TnpIoCtrlHead = TnpIoCtrlHead(
            commandType = YiByteOrder.readShort(buf, 0, bigEndian).toInt() and 0xFFFF,
            commandNumber = YiByteOrder.readShort(buf, 2, bigEndian),
            exHeaderSize = YiByteOrder.readShort(buf, 4, bigEndian),
            dataSize = YiByteOrder.readShort(buf, 6, bigEndian),
            authResult = YiByteOrder.readInt(buf, 8, bigEndian)
        )
    }
}

object TnpFrameHead {
    const val LEN = 24

    fun buildAudioSendHeader(timestamp: Int, bigEndian: Boolean): ByteArray {
        val out = ByteArray(LEN)
        System.arraycopy(YiByteOrder.shortToBytes(AvFrame.CODEC_AUDIO_AAC.toShort(), bigEndian), 0, out, 0, 2)
        out[2] = 2 // audio flags
        System.arraycopy(YiByteOrder.intToBytes(timestamp, bigEndian), 0, out, 12, 4)
        return out
    }
}

class AvFrame(
    val codecId: Int,
    val flags: Byte,
    val liveFlag: Byte,
    val useCount: Byte,
    val frmNo: Int,
    val videoWidth: Int,
    val videoHeight: Int,
    val timestampSec: Int,
    val timestampMs: Int,
    val data: ByteArray
) {
    val isIFrame: Boolean get() = (flags.toInt() and 1) == 1
    val isLive: Boolean get() = (liveFlag.toInt() and 1) == 0
    val isH265: Boolean get() = codecId == CODEC_VIDEO_H265
    val presentationTimeUs: Long
        get() = ((timestampSec.toLong() and 0xFFFFFFFFL) * 1000L + timestampMs.toLong()) * 1000L

    companion object {
        const val HEADER_LEN = 24
        const val CODEC_VIDEO_H264 = 78
        const val CODEC_VIDEO_H265 = 81
        const val CODEC_AUDIO_AAC = 138
        const val CODEC_AUDIO_PCM_G711 = 140
        const val CODEC_AUDIO_G726 = 143

        fun parseTnp(buf: ByteArray, totalSize: Int, bigEndian: Boolean): AvFrame? {
            if (totalSize <= HEADER_LEN) return null
            val payloadSize = totalSize - HEADER_LEN
            val payload = ByteArray(payloadSize)
            System.arraycopy(buf, HEADER_LEN, payload, 0, payloadSize)
            return AvFrame(
                codecId = YiByteOrder.readShort(buf, 0, bigEndian).toInt() and 0xFFFF,
                flags = buf[2],
                liveFlag = buf[3],
                useCount = buf[5],
                frmNo = YiByteOrder.readShort(buf, 6, bigEndian).toInt() and 0xFFFF,
                videoWidth = YiByteOrder.readShort(buf, 8, bigEndian).toInt() and 0xFFFF,
                videoHeight = YiByteOrder.readShort(buf, 10, bigEndian).toInt() and 0xFFFF,
                timestampSec = YiByteOrder.readInt(buf, 12, bigEndian),
                timestampMs = YiByteOrder.readInt(buf, 20, bigEndian),
                data = payload
            )
        }

        fun parseTutk(frameInfo: ByteArray, payload: ByteArray, bigEndian: Boolean): AvFrame {
            return AvFrame(
                codecId = YiByteOrder.readShort(frameInfo, 0, bigEndian).toInt() and 0xFFFF,
                flags = frameInfo[2],
                liveFlag = frameInfo[3],
                useCount = frameInfo[5],
                frmNo = YiByteOrder.readShort(frameInfo, 6, bigEndian).toInt() and 0xFFFF,
                videoWidth = YiByteOrder.readShort(frameInfo, 8, bigEndian).toInt() and 0xFFFF,
                videoHeight = YiByteOrder.readShort(frameInfo, 10, bigEndian).toInt() and 0xFFFF,
                timestampSec = YiByteOrder.readInt(frameInfo, 12, bigEndian),
                timestampMs = if (frameInfo.size >= 24) YiByteOrder.readInt(frameInfo, 20, bigEndian) else 0,
                data = payload
            )
        }
    }
}
