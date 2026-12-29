package com.bonux.yihome.p2p

import android.content.Context
import com.bonux.yihome.cloud.CameraAlertEvent
import com.bonux.yihome.cloud.CameraDeviceInfo
import com.bonux.yihome.cloud.P2pTransportType
import com.bonux.yihome.cloud.YiDevice

enum class StreamConnectionState {
    IDLE,
    CONNECTING,
    CONNECTED,
    STREAMING,
    ERROR,
    DISCONNECTED
}

data class ConnectionDiagnostics(
    val transport: String = "",
    val mode: String = "",
    val remoteIp: String = "",
    val connectTimeMs: Int = 0
)

interface CameraStreamListener {
    fun onStateChanged(state: StreamConnectionState, message: String = "")
    fun onDiagnostics(info: ConnectionDiagnostics)
    fun onVideoFrame(frame: AvFrame)
    fun onAudioFrame(frame: AvFrame)
    fun onSdEvents(segments: List<SdRecordSegment>)
    fun onSdAvailableDays(dayStartMillis: List<Long>) {}
    fun onP2pAlertEvents(events: List<CameraAlertEvent>) {}
    fun onDeviceInfo(info: CameraDeviceInfo) {}
    fun onPresetsUpdated(presets: List<Int>) {}
    fun onPlaybackTimestamp(localTimeMs: Long) {}
    fun onCommandFeedback(message: String) {}
    fun onPasswordInvalid()
    fun onLog(line: String)
}

interface CameraStreamClient {
    fun connect(forceRelayOverride: Boolean = false)
    fun startLive(resolution: Int = YiIoCtrl.RESOLUTION_HD)
    fun setResolution(resolution: Int)
    fun setAudioEnabled(enabled: Boolean)

    // microSD archive & on-camera alerts
    fun requestDeviceInfo()
    fun requestSdAvailableDays(daysBack: Int = 30)
    fun requestSdEvents(dayStartLocalMs: Long, dayEndLocalMs: Long)
    fun requestP2pAlertEvents(startSec: Int, endSec: Int)
    fun seekToSdRecord(targetLocalMs: Long)
    fun setPlaybackSpeed(speed: Int)

    // PTZ
    fun ptzMove(direction: PtzDirection, speed: Int = 0)
    fun ptzStop()
    fun ptzHome()
    fun ptzAddPreset()
    fun ptzCallPreset(index: Int)
    fun ptzDeletePreset(index: Int)
    fun setMotionTracking(enabled: Boolean)

    // Two-way talkback
    fun startTalking()
    fun sendTalkAudio(adtsFrame: ByteArray)
    fun stopTalking()

    // Camera settings over P2P
    fun setCameraEnabled(enabled: Boolean)
    fun setLedEnabled(enabled: Boolean)
    fun setImageFlip(flipped: Boolean)
    fun setDayNightMode(mode: Int)
    fun setSpeakerVolume(volume: Int)
    fun setRecordMode(mode: Int)
    fun setLdcEnabled(enabled: Boolean)
    fun setMicEnabled(enabled: Boolean)
    fun setMotionDetectionEnabled(enabled: Boolean)
    fun setHumanDetectionEnabled(enabled: Boolean)
    fun setAlarmSensitivity(level: Int)
    fun setBabyCryingEnabled(enabled: Boolean)
    fun setAbnormalSoundEnabled(enabled: Boolean)
    fun setAlarmRingEnabled(enabled: Boolean)
    fun safeEjectSdCard()
    fun setWifiSwitchMode(mode: Int)
    fun formatSdCard()
    fun rebootCamera()

    fun disconnect()

    companion object {
        fun create(context: Context, device: YiDevice, listener: CameraStreamListener): CameraStreamClient {
            return when (device.transportType) {
                P2pTransportType.TNP -> TnpCameraClient(context, device, listener)
                P2pTransportType.TUTK, P2pTransportType.UNKNOWN -> TutkCameraClient(context, device, listener)
            }
        }
    }
}
