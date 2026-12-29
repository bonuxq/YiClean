package com.bonux.yihome.cloud

import android.content.Context
import androidx.annotation.StringRes
import com.bonux.yihome.R

enum class P2pTransportType(val label: String) {
    TNP("TNP"),
    TUTK("TUTK"),
    UNKNOWN("Unknown");

    companion object {
        fun detect(p2pId: String): P2pTransportType {
            if (p2pId.isBlank()) return UNKNOWN
            if (p2pId.startsWith("TNP") && p2pId.split("-").size == 3) {
                return TNP
            }
            return TUTK
        }
    }
}

data class YiSession(
    val region: YiRegion,
    val email: String,
    val userId: String,
    val token: String,
    val tokenSecret: String,
    val displayName: String = ""
)

data class TnpInfo(
    val did: String,
    val initString: String,
    val licenseRaw: String
) {
    val deviceLicenseKey: String
        get() = licenseRaw.substringBefore(":")

    val groupLicenseKey: String
        get() = licenseRaw.substringAfter(":", "")
}

enum class BindCheckState {
    WAITING,
    SUCCESS,
    ALREADY_BOUND_OR_WRONG_REGION,
    EXPIRED,
    NOT_FOUND,
    SERVER_ERROR
}

data class BindCheckResult(
    val state: BindCheckState,
    val ret: Int,
    val checkAfterSec: Int = 3,
    val uid: String = ""
)

enum class CameraAlertType {
    MOTION,
    HUMAN,
    BABY_CRYING,
    ABNORMAL_SOUND,
    VEHICLE,
    PET,
    FACE,
    OTHER
}

data class CameraAlertEvent(
    val id: String,
    val uid: String,
    val timestampMs: Long,
    val durationSec: Int = 0,
    val type: CameraAlertType = CameraAlertType.MOTION,
    val rawType: Int = 0,
    val description: String = "",
    val fromP2p: Boolean = false
)

data class ShareRecord(
    val shareId: Int,
    val uid: String,
    val email: String,
    val shareRight: Int, // 0 = view only, 1 = view + control
    val status: Int, // 0 = pending, 1 = accepted
    val isIncoming: Boolean = false
)

data class CameraDeviceInfo(
    val interfaceVersion: Int = 0,
    val hardwareVersion: Int = 0,
    val isUtc: Boolean = true,
    val tfStatus: Int = -1,
    val sdTotalMb: Int = 0,
    val sdFreeMb: Int = 0,
    val cameraOff: Boolean = false,
    val ledOff: Boolean = false,
    val flipped: Boolean = false,
    val dayNightMode: Int = 1, // 1=Auto, 2=Off, 3=Always On
    val speakerVolume: Int = 0,
    val recordMode: Int = 0, // 0=Event/Motion only, 1=24/7 Continuous, 2=Smart
    val presets: List<Int> = emptyList(),
    val motionTracking: Boolean = false,
    val hasPtzSection: Boolean = false,
    // Extended settings from DEVINFO_RESP (817)
    val ldcMode: Int = 0, // 0=Off, !=0=On
    val micMode: Int = 0, // 101=Mic Off, else Mic On
    val alarmSensitivity: Int = 1, // 0=High, 1=Medium, 2=Low
    val humanDetectMode: Int = 0, // 1=On (v2_alarm_mode or v1_extend_human_detect)
    val alarmState: Int = -1, // -1=unknown, 0=Off, 1=On (hw 252/253)
    val babyCryingMode: Int = 0, // 0=unsupported, 1=Off, 2=On
    val abnormalSoundMode: Int = 0, // 0=unsupported, 1=Off, 2=On
    val alarmRingMode: Int = 0, // 0=unsupported, 1=Off, 2=On
    val safeRemoveSdSupported: Boolean = false,
    val wifiSwitchSupported: Boolean = false,
    // Telemetry
    val lossRate: Int = 0,
    val internetLossRate: Int = 0,
    val batteryPercent: Int = 0,
    val chargerPlugin: Boolean = false,
    val signalQuality: Int = 0
) {
    val hasSdCard: Boolean
        get() = tfStatus == 1 || (tfStatus == 0 && sdTotalMb > 0)

    val isLdcEnabled: Boolean
        get() = ldcMode != 0

    val isMicEnabled: Boolean
        get() = micMode != 101

    val isHumanDetectEnabled: Boolean
        get() = humanDetectMode == 1

    val isBabyCryingSupported: Boolean
        get() = babyCryingMode > 0

    val isBabyCryingEnabled: Boolean
        get() = babyCryingMode == 2

    val isAbnormalSoundSupported: Boolean
        get() = abnormalSoundMode > 0

    val isAbnormalSoundEnabled: Boolean
        get() = abnormalSoundMode == 2

    val isAlarmRingSupported: Boolean
        get() = alarmRingMode > 0

    val isAlarmRingEnabled: Boolean
        get() = alarmRingMode == 2

    val isContinuousRecord: Boolean
        get() = recordMode == 1

    fun formatTfStatus(context: Context): String = when (tfStatus) {
        1 -> if (sdTotalMb > 0) {
            context.getString(R.string.sd_status_ok_space_fmt, sdFreeMb, sdTotalMb)
        } else {
            context.getString(R.string.sd_status_installed)
        }
        0 -> if (sdTotalMb > 0) {
            context.getString(R.string.sd_status_ok_space_fmt, sdFreeMb, sdTotalMb)
        } else {
            context.getString(R.string.sd_status_not_detected)
        }
        2 -> context.getString(R.string.sd_status_error)
        3 -> context.getString(R.string.sd_status_formatting)
        5 -> context.getString(R.string.sd_status_unsupported)
        else -> context.getString(R.string.sd_status_unknown)
    }
}

data class YiDevice(
    val uid: String,
    val showDid: String,
    val name: String,
    val model: String,
    val firmwareVersion: String,
    val online: Boolean,
    val lastOnlineTimeMs: Long = -1L,
    val onlineVerifiedByP2p: Boolean = false,
    val state: Int,
    val isShared: Boolean,
    val hasPincode: Boolean,
    val viewPassword: String,
    val isMediaEncrypted: Boolean,
    val forceRelay: Boolean,
    val wakeup: Boolean,
    val localIp: String,
    val ssid: String,
    val isRegionUtcDefault: Boolean = true,
    val p2pId: String = uid,
    val transportType: P2pTransportType = P2pTransportType.detect(p2pId),
    val tnpServerString: String = "",
    val tnpLicenseKey: String = "",
    val reconnectNonce: Int = 0
) {
    val tnpDeviceLicenseKey: String
        get() = tnpLicenseKey.substringBefore(":")

    val isBigEndian: Boolean
        get() = transportType == P2pTransportType.TNP

    val likelySupportsPtz: Boolean
        get() {
            val m = model.lowercase()
            return listOf(
                "dome", "360", "ball", "ptz",
                "y25", "y30", "y31", "y32",
                "h30", "h31", "h32", "h50", "h51", "h52", "h53", "h60",
                "r30", "r35", "r36", "r37", "r40"
            ).any { m.contains(it) }
        }
}

class YiCloudException(
    val code: Int,
    override val message: String,
    @param:StringRes val messageResId: Int? = null,
    val messageArgs: List<Any> = emptyList()
) : Exception(message)
