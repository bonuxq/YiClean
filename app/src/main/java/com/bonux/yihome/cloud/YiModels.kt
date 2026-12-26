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
    val recordMode: Int = 0,
    val presets: List<Int> = emptyList(),
    val motionTracking: Boolean = false,
    val hasPtzSection: Boolean = false
) {
    val hasSdCard: Boolean
        get() = tfStatus == 1 || (tfStatus == 0 && sdTotalMb > 0)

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
