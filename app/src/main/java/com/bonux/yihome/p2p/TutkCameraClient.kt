package com.bonux.yihome.p2p

import android.content.Context
import com.bonux.yihome.R
import com.bonux.yihome.cloud.YiCrypto
import com.bonux.yihome.cloud.YiDevice
import com.tutk.IOTC.AVAPIs
import com.tutk.IOTC.IOTCAPIs
import com.tutk.IOTC.St_SInfoEx
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class TutkCameraClient(
    private val context: Context,
    private val device: YiDevice,
    private val listener: CameraStreamListener
) : CameraStreamClient {

    private val running = AtomicBoolean(false)
    @Volatile
    private var sid: Int = -1
    @Volatile
    private var avIndex: Int = -1
    @Volatile
    private var talkServIndex: Int = -1
    @Volatile
    private var talkChannel: Int = -1
    @Volatile
    private var useCount: Byte = 0
    @Volatile
    private var audioEnabled: Boolean = false
    @Volatile
    private var isTalking: Boolean = false
    @Volatile
    private var isSdPlaybackMode: Boolean = false
    @Volatile
    private var hasReceivedFirstFrame: Boolean = false
    @Volatile
    private var effectiveIsUtc: Boolean = device.isRegionUtcDefault
    @Volatile
    private var lastPlaybackTsReportMs: Long = 0L

    private val ioQueue = LinkedBlockingQueue<Pair<Int, ByteArray>>()
    private val talkAudioQueue = LinkedBlockingQueue<ByteArray>(32)
    private val talkSeq = AtomicInteger(0)
    private val threads = mutableListOf<Thread>()
    private val sdEventsBuffer = mutableListOf<SdRecordSegment>()
    @Volatile
    private var pendingSdDayRange: Pair<Long, Long> = 0L to 0L

    override fun connect(forceRelayOverride: Boolean) {
        if (!running.compareAndSet(false, true)) return
        hasReceivedFirstFrame = false
        isSdPlaybackMode = false
        isTalking = false
        ioQueue.clear()
        talkAudioQueue.clear()

        val connectThread = Thread({
            try {
                listener.onStateChanged(StreamConnectionState.CONNECTING, context.getString(R.string.p2p_init_tutk))
                NativeLibLoader.ensureTutkInitialized { listener.onLog(it) }

                val t0 = System.currentTimeMillis()
                val sessionId = IOTCAPIs.IOTC_Get_SessionID()
                if (sessionId < 0) {
                    failWithError(context.getString(R.string.p2p_err_generic_tutk_fmt, sessionId))
                    return@Thread
                }
                listener.onStateChanged(StreamConnectionState.CONNECTING, context.getString(R.string.p2p_connect_tutk))
                val connectedSid = IOTCAPIs.IOTC_Connect_ByUID_Parallel(device.p2pId, sessionId)
                val elapsed = (System.currentTimeMillis() - t0).toInt()
                listener.onLog("IOTC_Connect_ByUID_Parallel(${device.p2pId}) -> $connectedSid (${elapsed}ms)")

                if (!running.get()) {
                    if (connectedSid >= 0) IOTCAPIs.IOTC_Session_Close(connectedSid)
                    return@Thread
                }
                if (connectedSid < 0) {
                    failWithError(explainTutkError(connectedSid))
                    return@Thread
                }
                sid = connectedSid

                val sInfo = St_SInfoEx()
                if (IOTCAPIs.IOTC_Session_Check_Ex(connectedSid, sInfo) >= 0) {
                    val mode = when (sInfo.Mode.toInt()) {
                        0 -> "P2P"
                        1 -> "Relay"
                        2 -> "LAN"
                        else -> "Unknown"
                    }
                    val remoteIp = String(sInfo.RemoteIP).substringBefore('\u0000')
                    listener.onDiagnostics(
                        ConnectionDiagnostics(
                            transport = "TUTK",
                            mode = mode,
                            remoteIp = "$remoteIp:${sInfo.RemotePort}",
                            connectTimeMs = elapsed
                        )
                    )
                    listener.onLog("TUTK mode=$mode, remote=$remoteIp:${sInfo.RemotePort}")
                }

                val srvType = IntArray(1)
                val resend = IntArray(1)
                val av = if (device.isMediaEncrypted) {
                    val nonce = YiCrypto.genNonce(15)
                    val pwd = YiCrypto.computeP2pAuthPassword(nonce, device.viewPassword)
                    AVAPIs.avClientStart2(connectedSid, nonce, pwd, 15, srvType, 0, resend)
                } else {
                    AVAPIs.avClientStart2(connectedSid, "admin", device.viewPassword, 15, srvType, 0, resend)
                }
                listener.onLog("avClientStart2 -> $av (resend=${resend[0]})")

                if (!running.get()) {
                    if (av >= 0) AVAPIs.avClientStop(av)
                    IOTCAPIs.IOTC_Session_Close(connectedSid)
                    return@Thread
                }
                if (av == AVAPIs.AV_ER_WRONG_VIEWACCorPWD) {
                    listener.onPasswordInvalid()
                    failWithError(context.getString(R.string.p2p_wrong_password_tutk))
                    return@Thread
                }
                if (av < 0) {
                    failWithError(explainTutkError(av))
                    return@Thread
                }

                avIndex = av
                listener.onStateChanged(StreamConnectionState.CONNECTED, context.getString(R.string.p2p_tutk_channel_open))
                startWorkerThreads()
                startLive(YiIoCtrl.RESOLUTION_HD)
                requestDeviceInfo()
            } catch (t: Throwable) {
                listener.onLog("TUTK exception: ${t.message}")
                failWithError(context.getString(R.string.p2p_tutk_exception_fmt, t.message ?: t.javaClass.simpleName))
            }
        }, "TutkConnect")
        registerThread(connectThread)
        connectThread.start()
    }

    override fun startLive(resolution: Int) {
        val wasSd = isSdPlaybackMode
        isSdPlaybackMode = false
        if (wasSd) {
            val stopOp = if (device.isMediaEncrypted) {
                YiIoCtrl.IOTYPE_USER_IPCAM_RECORD_PLAYCONTROL2
            } else {
                YiIoCtrl.IOTYPE_USER_IPCAM_RECORD_PLAYCONTROL
            }
            ioQueue.offer(
                stopOp to YiIoCtrl.buildPlayRecordControl(
                    command = 1,
                    deviceClockMillis = null,
                    useCount = 0,
                    bigEndian = false
                )
            )
        }
        val nextCount = incrementUseCount()
        val op = if (device.isMediaEncrypted) YiIoCtrl.IOTYPE_USER_IPCAM_START2 else YiIoCtrl.IOTYPE_USER_IPCAM_START
        ioQueue.offer(op to YiByteOrder.intToBytes(nextCount.toInt() and 0xFF, bigEndian = false))
        if (audioEnabled) {
            ioQueue.offer(YiIoCtrl.IOTYPE_USER_IPCAM_AUDIOSTART to ByteArray(8))
        }
    }

    override fun setResolution(resolution: Int) {
        val nextCount = incrementUseCount()
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_RESOLUTION to
                YiIoCtrl.buildSetResolution(resolution, nextCount, bigEndian = false)
        )
    }

    override fun setAudioEnabled(enabled: Boolean) {
        audioEnabled = enabled
        if (avIndex >= 0) {
            val op = if (enabled) YiIoCtrl.IOTYPE_USER_IPCAM_AUDIOSTART else YiIoCtrl.IOTYPE_USER_IPCAM_AUDIOSTOP
            ioQueue.offer(op to ByteArray(8))
        }
    }

    override fun requestDeviceInfo() {
        ioQueue.offer(YiIoCtrl.IOTYPE_USER_IPCAM_DEVINFO_REQ to ByteArray(4))
    }

    override fun requestSdAvailableDays(daysBack: Int) {
        // Legacy TUTK cameras list events directly per day
    }

    override fun requestP2pAlertEvents(startSec: Int, endSec: Int) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_GET_ALARM_EVENT_LIST_REQ to
                YiIoCtrl.buildTnpEpochRangeReq(startSec, endSec, bigEndian = false)
        )
    }

    override fun requestSdEvents(dayStartLocalMs: Long, dayEndLocalMs: Long) {
        pendingSdDayRange = dayStartLocalMs to dayEndLocalMs
        synchronized(sdEventsBuffer) { sdEventsBuffer.clear() }
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_LISTEVENT_REQ to
                YiIoCtrl.buildEventListReq(dayStartLocalMs, dayEndLocalMs, bigEndian = false, isUtc = effectiveIsUtc)
        )
    }

    override fun seekToSdRecord(targetLocalMs: Long) {
        isSdPlaybackMode = true
        lastPlaybackTsReportMs = 0L
        val nextCount = incrementUseCount()
        val deviceClockMs = YiTimeUtil.localToDeviceMs(targetLocalMs, effectiveIsUtc)
        val op = if (device.isMediaEncrypted) {
            YiIoCtrl.IOTYPE_USER_IPCAM_RECORD_PLAYCONTROL2
        } else {
            YiIoCtrl.IOTYPE_USER_IPCAM_RECORD_PLAYCONTROL
        }
        ioQueue.offer(
            op to YiIoCtrl.buildPlayRecordControl(
                command = 16,
                deviceClockMillis = deviceClockMs,
                useCount = nextCount,
                bigEndian = false
            )
        )
    }

    override fun setPlaybackSpeed(speed: Int) {
        val clamped = when {
            speed >= 4 -> 4
            speed >= 2 -> 2
            else -> 1
        }
        val nextCount = incrementUseCount()
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_RECORD_SPEED to
                YiIoCtrl.buildSetPlaySpeed(clamped, nextCount, bigEndian = false)
        )
    }

    // --- PTZ ---
    override fun ptzMove(direction: PtzDirection, speed: Int) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_PTZ_DIRECTION_CTRL to
                YiIoCtrl.buildPtzDirection(direction, speed, bigEndian = false)
        )
    }

    override fun ptzStop() {
        ioQueue.offer(YiIoCtrl.IOTYPE_USER_PTZ_CTRL_STOP to ByteArray(4))
    }

    override fun ptzHome() {
        ioQueue.offer(YiIoCtrl.IOTYPE_USER_PTZ_HOME to ByteArray(4))
    }

    override fun ptzAddPreset() {
        ioQueue.offer(YiIoCtrl.IOTYPE_USER_PTZ_PRESET_ADD_REQ to ByteArray(4))
    }

    override fun ptzCallPreset(index: Int) {
        ioQueue.offer(YiIoCtrl.IOTYPE_USER_PTZ_PRESET_CALL to YiByteOrder.intToBytes(index, bigEndian = false))
    }

    override fun ptzDeletePreset(index: Int) {
        ioQueue.offer(YiIoCtrl.IOTYPE_USER_PTZ_PRESET_DEL_REQ to YiByteOrder.intToBytes(index, bigEndian = false))
    }

    override fun setMotionTracking(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_PTZ_SET_MOTION_TRACK_REQ to
                YiByteOrder.intToBytes(if (enabled) 1 else 0, bigEndian = false)
        )
    }

    // --- Two-way Talkback (TUTK reverse server channel) ---
    override fun startTalking() {
        val curSid = sid
        if (curSid < 0 || avIndex < 0) return
        talkAudioQueue.clear()
        talkSeq.set(0)
        isTalking = true
        spawn("TutkStartTalk") {
            val ch = IOTCAPIs.IOTC_Session_Get_Free_Channel(curSid)
            if (ch < 0) {
                listener.onLog("TUTK no free channel for talkback ($ch)")
                isTalking = false
                return@spawn
            }
            talkChannel = ch
            ioQueue.offer(
                YiIoCtrl.IOTYPE_USER_IPCAM_SPEAKERSTART to
                    YiByteOrder.intToBytes(ch, bigEndian = false)
            )
            val srv = AVAPIs.avServStart(curSid, null, null, 10, 0, ch)
            listener.onLog("TUTK avServStart(ch=$ch) -> $srv")
            if (srv >= 0 && isTalking) {
                talkServIndex = srv
            } else {
                isTalking = false
                if (srv >= 0) runCatching { AVAPIs.avServStop(srv) }
            }
        }
    }

    override fun sendTalkAudio(adtsFrame: ByteArray) {
        if (!isTalking || talkServIndex < 0 || adtsFrame.isEmpty()) return
        if (talkAudioQueue.remainingCapacity() == 0) {
            talkAudioQueue.poll()
        }
        talkAudioQueue.offer(adtsFrame.copyOf())
    }

    override fun stopTalking() {
        val wasTalking = isTalking
        isTalking = false
        talkAudioQueue.clear()
        val srv = talkServIndex
        val ch = talkChannel
        val curSid = sid
        talkServIndex = -1
        talkChannel = -1
        if (wasTalking && avIndex >= 0) {
            ioQueue.offer(YiIoCtrl.IOTYPE_USER_IPCAM_SPEAKERSTOP to ByteArray(8))
        }
        if (srv >= 0 || (curSid >= 0 && ch >= 0)) {
            Thread({
                if (curSid >= 0 && ch >= 0) runCatching { AVAPIs.avServExit(curSid, ch) }
                if (srv >= 0) runCatching { AVAPIs.avServStop(srv) }
            }, "TutkStopTalk").start()
        }
    }

    // --- Camera Settings ---
    override fun setCameraEnabled(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_CLOSE_CAMERA_REQ to
                YiByteOrder.intToBytes(if (enabled) 0 else 1, bigEndian = false)
        )
    }

    override fun setLedEnabled(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_CLOSE_LIGHT_REQ to
                YiByteOrder.intToBytes(if (enabled) 0 else 1, bigEndian = false)
        )
    }

    override fun setImageFlip(flipped: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_MIRROR_FLIP to
                YiByteOrder.intToBytes(if (flipped) 1 else 0, bigEndian = false)
        )
    }

    override fun setDayNightMode(mode: Int) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_DAYNIGHT_MODE to
                YiIoCtrl.buildDayNightMode(mode.coerceIn(1, 3), bigEndian = false)
        )
    }

    override fun setSpeakerVolume(volume: Int) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_SPEAKER_VOLUME to
                YiByteOrder.intToBytes(volume.coerceIn(0, 100), bigEndian = false)
        )
    }

    override fun setRecordMode(mode: Int) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_RECORD_MODE to
                YiIoCtrl.buildRecordMode(mode, bigEndian = false)
        )
    }

    override fun setLdcEnabled(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_LDC to
                YiByteOrder.intToBytes(if (enabled) 1 else 0, bigEndian = false)
        )
    }

    override fun setMicEnabled(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_MIC_VOLUME to
                YiIoCtrl.buildMicEnabled(enabled, bigEndian = false)
        )
    }

    override fun setMotionDetectionEnabled(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_REQ to
                YiByteOrder.intToBytes(if (enabled) 1 else 0, bigEndian = false)
        )
    }

    override fun setHumanDetectionEnabled(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_MODE to
                YiByteOrder.intToBytes(if (enabled) 1 else 0, bigEndian = false)
        )
    }

    override fun setAlarmSensitivity(level: Int) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_SENSITIVITY to
                YiIoCtrl.buildAlarmSensitivity(level, bigEndian = false)
        )
    }

    override fun setBabyCryingEnabled(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_BABY_CRYING_MODE to
                YiIoCtrl.buildTwoStateFeature(enabled, bigEndian = false)
        )
    }

    override fun setAbnormalSoundEnabled(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ABNORMAL_SOUND to
                YiIoCtrl.buildTwoStateFeature(enabled, bigEndian = false)
        )
    }

    override fun setAlarmRingEnabled(enabled: Boolean) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_RING to
                YiIoCtrl.buildTwoStateFeature(enabled, bigEndian = false)
        )
    }

    override fun safeEjectSdCard() {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_TF_UMOUNT to
                YiByteOrder.intToBytes(0, bigEndian = false)
        )
    }

    override fun setWifiSwitchMode(mode: Int) {
        ioQueue.offer(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_WIFI_SWITCH to
                YiByteOrder.intToBytes(mode, bigEndian = false)
        )
    }

    override fun formatSdCard() {
        ioQueue.offer(YiIoCtrl.IOTYPE_USER_IPCAM_SET_TF_FORMAT to ByteArray(4))
    }

    override fun rebootCamera() {
        ioQueue.offer(YiIoCtrl.IOTYPE_USER_IPCAM_REBOOT_PHONE_REQ to ByteArray(8))
        listener.onCommandFeedback(context.getString(R.string.p2p_reboot_sent))
    }

    override fun disconnect() {
        if (!running.getAndSet(false)) return
        isTalking = false
        val curAv = avIndex
        val curSid = sid
        val curTalk = talkServIndex
        val curTalkCh = talkChannel
        avIndex = -1
        sid = -1
        talkServIndex = -1
        talkChannel = -1
        ioQueue.clear()
        talkAudioQueue.clear()
        synchronized(threads) {
            threads.forEach { it.interrupt() }
            threads.clear()
        }
        Thread({
            if (curSid >= 0 && curTalkCh >= 0) runCatching { AVAPIs.avServExit(curSid, curTalkCh) }
            if (curTalk >= 0) runCatching { AVAPIs.avServStop(curTalk) }
            if (curAv >= 0) {
                runCatching { AVAPIs.avSendIOCtrlExit(curAv) }
                runCatching { AVAPIs.avClientStop(curAv) }
            }
            if (curSid >= 0) {
                runCatching { IOTCAPIs.IOTC_Connect_Stop_BySID(curSid) }
                runCatching { IOTCAPIs.IOTC_Session_Close(curSid) }
            }
            listener.onLog("TUTK disconnected")
        }, "TutkClose").start()
        listener.onStateChanged(StreamConnectionState.DISCONNECTED, context.getString(R.string.p2p_disconnected))
    }

    private fun startWorkerThreads() {
        spawn("TutkSendIO") { runSendIoCtrl() }
        spawn("TutkRecvIO") { runRecvIoCtrl() }
        spawn("TutkRecvVideo") { runRecvVideo() }
        spawn("TutkRecvAudio") { runRecvAudio() }
        spawn("TutkSendAudio") { runSendTalkAudio() }
    }

    private fun runSendTalkAudio() {
        while (running.get()) {
            val srv = talkServIndex
            if (srv < 0 || !isTalking) {
                sleepQuietly(60)
                continue
            }
            val payload = try {
                talkAudioQueue.poll(100, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                break
            } ?: continue
            if (!isTalking) continue
            val ts = talkSeq.incrementAndGet() * 20
            val frameHead = TnpFrameHead.buildAudioSendHeader(ts, bigEndian = false)
            AVAPIs.avSendAudioData(srv, payload, payload.size, frameHead, frameHead.size)
        }
    }

    private fun runSendIoCtrl() {
        while (running.get()) {
            val av = avIndex
            if (av < 0) {
                sleepQuietly(50)
                continue
            }
            val item = try {
                ioQueue.poll(100, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                break
            } ?: continue
            val ret = AVAPIs.avSendIOCtrl(av, item.first, item.second, item.second.size)
            listener.onLog("TUTK TX cmd=0x${item.first.toString(16)} len=${item.second.size} -> $ret")
            if (ret < 0 && running.get()) {
                failWithError(explainTutkError(ret))
                break
            }
        }
    }

    private fun runRecvIoCtrl() {
        val ioType = IntArray(1)
        val buf = ByteArray(4096)
        while (running.get()) {
            val av = avIndex
            if (av < 0) {
                sleepQuietly(50)
                continue
            }
            val ret = AVAPIs.avRecvIOCtrl(av, ioType, buf, buf.size, 200)
            if (ret >= 0) {
                val payload = buf.copyOf(ret)
                listener.onLog("TUTK RX cmd=0x${ioType[0].toString(16)} len=$ret")
                when (ioType[0]) {
                    YiIoCtrl.IOTYPE_USER_IPCAM_DEVINFO_RESP -> {
                        val info = YiIoCtrl.parseDeviceInfoResp(payload, bigEndian = false, defaultIsUtc = device.isRegionUtcDefault)
                        if (info != null) {
                            effectiveIsUtc = info.isUtc
                            listener.onDeviceInfo(info)
                            if (info.presets.isNotEmpty()) {
                                listener.onPresetsUpdated(info.presets)
                            }
                        }
                    }

                    YiIoCtrl.IOTYPE_USER_IPCAM_LISTEVENT_RESP -> {
                        val (part, done) = YiIoCtrl.parseTutkEventListResp(payload, bigEndian = false, isUtc = effectiveIsUtc)
                        synchronized(sdEventsBuffer) {
                            sdEventsBuffer.addAll(part)
                            if (done) {
                                listener.onSdEvents(sdEventsBuffer.sortedByDescending { it.startTimeMs })
                                sdEventsBuffer.clear()
                            }
                        }
                    }

                    YiIoCtrl.IOTYPE_USER_PTZ_PRESET_ADD_RESP,
                    YiIoCtrl.IOTYPE_USER_PTZ_PRESET_DEL_RESP -> {
                        val presets = YiIoCtrl.parsePtzPresetsResp(payload, bigEndian = false)
                        listener.onPresetsUpdated(presets)
                        requestDeviceInfo()
                    }

                    YiIoCtrl.IOTYPE_USER_IPCAM_GET_ALARM_EVENT_LIST_RESP -> {
                        val events = YiIoCtrl.parseTnpAlertEventsResp(payload, device.uid, bigEndian = false)
                        listener.onP2pAlertEvents(events)
                    }

                    YiIoCtrl.IOTYPE_USER_IPCAM_CLOSE_CAMERA_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_CLOSE_LIGHT_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_MIRROR_FLIP_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_DAYNIGHT_MODE_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_SPEAKER_VOLUME_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_RECORD_MODE_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_LDC_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_MIC_VOLUME_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_MODE_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_SENSITIVITY_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_BABY_CRYING_MODE_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_ABNORMAL_SOUND_RESP,
                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_RING_RESP,
                    YiIoCtrl.IOTYPE_USER_PTZ_SET_MOTION_TRACK_RESP -> {
                        val updated = YiIoCtrl.parseDeviceInfoResp(payload, bigEndian = false, defaultIsUtc = device.isRegionUtcDefault)
                        if (updated != null) {
                            effectiveIsUtc = updated.isUtc
                            listener.onDeviceInfo(updated)
                        } else {
                            requestDeviceInfo()
                        }
                    }

                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_TF_UMOUNT_RESP -> {
                        listener.onCommandFeedback(context.getString(R.string.p2p_sd_ejected))
                        val updated = YiIoCtrl.parseDeviceInfoResp(payload, bigEndian = false, defaultIsUtc = device.isRegionUtcDefault)
                        if (updated != null) listener.onDeviceInfo(updated) else requestDeviceInfo()
                    }

                    YiIoCtrl.IOTYPE_USER_IPCAM_SET_TF_FORMAT_RESP -> {
                        listener.onCommandFeedback(context.getString(R.string.p2p_sd_format_started))
                        requestDeviceInfo()
                    }
                }
            }
        }
    }

    private fun runRecvVideo() {
        val videoBuf = ByteArray(512 * 1024)
        val frameInfo = ByteArray(24)
        val outFrmSize = IntArray(1)
        val expectedSize = IntArray(1)
        val outInfoSize = IntArray(1)
        val frameNo = IntArray(1)

        if (avIndex >= 0) {
            runCatching { AVAPIs.avClientCleanVideoBuf(avIndex) }
        }
        var noDataCount = 0

        while (running.get()) {
            val av = avIndex
            if (av < 0) {
                sleepQuietly(50)
                continue
            }
            val ret = AVAPIs.avRecvFrameData2(
                av, videoBuf, videoBuf.size,
                outFrmSize, expectedSize,
                frameInfo, frameInfo.size, outInfoSize, frameNo
            )
            if (ret > 0) {
                noDataCount = 0
                val payload = videoBuf.copyOf(ret)
                val frame = AvFrame.parseTutk(frameInfo, payload, bigEndian = false)
                if (device.isMediaEncrypted && frame.isIFrame) {
                    YiCrypto.decryptVideoIFrameInPlace(frame.data, device.viewPassword)
                }
                if (!hasReceivedFirstFrame) {
                    hasReceivedFirstFrame = true
                    listener.onStateChanged(StreamConnectionState.STREAMING, context.getString(R.string.p2p_streaming))
                    listener.onLog("TUTK first frame: ${frame.videoWidth}x${frame.videoHeight}, codec=${frame.codecId}, I=${frame.isIFrame}")
                }
                if (isSdPlaybackMode && frame.timestampSec > 1_500_000_000) {
                    val now = System.currentTimeMillis()
                    if (now - lastPlaybackTsReportMs >= 800L) {
                        lastPlaybackTsReportMs = now
                        listener.onPlaybackTimestamp(frame.timestampSec.toLong() * 1000L)
                    }
                }
                listener.onVideoFrame(frame)
            } else if (ret == AVAPIs.AV_ER_DATA_NOREADY) {
                noDataCount++
                if (noDataCount > 350) {
                    failWithError(context.getString(R.string.p2p_no_video_timeout))
                    break
                }
                sleepQuietly(30)
            } else if (ret == AVAPIs.AV_ER_LOSED_THIS_FRAME || ret == AVAPIs.AV_ER_INCOMPLETE_FRAME) {
                sleepQuietly(15)
            } else if (ret < 0) {
                failWithError(explainTutkError(ret))
                break
            }
        }
    }

    private fun runRecvAudio() {
        val audioBuf = ByteArray(8192)
        val frameInfo = ByteArray(24)
        val frameNo = IntArray(1)

        while (running.get()) {
            val av = avIndex
            if (av < 0 || !audioEnabled) {
                sleepQuietly(60)
                continue
            }
            val ret = AVAPIs.avRecvAudioData(av, audioBuf, audioBuf.size, frameInfo, frameInfo.size, frameNo)
            if (ret > 0) {
                val payload = audioBuf.copyOf(ret)
                val frame = AvFrame.parseTutk(frameInfo, payload, bigEndian = false)
                listener.onAudioFrame(frame)
            } else if (ret == AVAPIs.AV_ER_DATA_NOREADY) {
                sleepQuietly(25)
            } else if (ret == AVAPIs.AV_ER_SESSION_CLOSE_BY_REMOTE || ret == AVAPIs.AV_ER_REMOTE_TIMEOUT_DISCONNECT) {
                break
            }
        }
    }

    private fun incrementUseCount(): Byte {
        useCount = ((useCount.toInt() + 1) and 0x7F).toByte()
        if (useCount == 0.toByte()) useCount = 1
        return useCount
    }

    private fun failWithError(message: String) {
        if (!running.getAndSet(false)) return
        isTalking = false
        val curAv = avIndex
        val curSid = sid
        avIndex = -1
        sid = -1
        Thread({
            if (curAv >= 0) runCatching { AVAPIs.avClientStop(curAv) }
            if (curSid >= 0) runCatching { IOTCAPIs.IOTC_Session_Close(curSid) }
        }, "TutkErrClose").start()
        listener.onStateChanged(StreamConnectionState.ERROR, message)
    }

    private fun spawn(name: String, block: () -> Unit) {
        val t = Thread(block, name)
        registerThread(t)
        t.start()
    }

    private fun registerThread(t: Thread) {
        synchronized(threads) { threads.add(t) }
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }

    private fun explainTutkError(code: Int): String = when (code) {
        IOTCAPIs.IOTC_ER_DEVICE_OFFLINE, IOTCAPIs.IOTC_ER_CAN_NOT_FIND_DEVICE ->
            context.getString(R.string.p2p_err_offline, code)
        IOTCAPIs.IOTC_ER_TIMEOUT, AVAPIs.AV_ER_TIMEOUT ->
            context.getString(R.string.p2p_err_timeout, code)
        IOTCAPIs.IOTC_ER_DEVICE_EXCEED_MAX_SESSION ->
            context.getString(R.string.p2p_err_max_sessions_fmt, code)
        AVAPIs.AV_ER_WRONG_VIEWACCorPWD ->
            context.getString(R.string.p2p_wrong_password_tutk)
        AVAPIs.AV_ER_SESSION_CLOSE_BY_REMOTE, IOTCAPIs.IOTC_ER_SESSION_CLOSE_BY_REMOTE ->
            context.getString(R.string.p2p_err_closed_remote, code)
        else -> context.getString(R.string.p2p_err_generic_tutk_fmt, code)
    }
}
