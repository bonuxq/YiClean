package com.bonux.yihome.p2p

import android.content.Context
import com.bonux.yihome.R
import com.bonux.yihome.cloud.CameraDeviceInfo
import com.bonux.yihome.cloud.YiCrypto
import com.bonux.yihome.cloud.YiDevice
import com.p2p.pppp_api.PPPP_APIs
import com.tnp.model.st_PPPP_Session
import java.util.PriorityQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class TnpCameraClient(
    private val context: Context,
    private val device: YiDevice,
    private val listener: CameraStreamListener
) : CameraStreamClient {

    private val running = AtomicBoolean(false)
    @Volatile
    private var sessionHandle: Int = -1
    @Volatile
    private var tnpHeaderVersion: Byte = 2
    @Volatile
    private var needDetectHeaderVersion: Boolean = true
    @Volatile
    private var firstCommandToResend: IoCtrlCommand? = null
    @Volatile
    private var useCount: Byte = 0
    @Volatile
    private var currentResolution: Int = YiIoCtrl.RESOLUTION_HD
    @Volatile
    private var audioEnabled: Boolean = false
    @Volatile
    private var isTalking: Boolean = false
    @Volatile
    private var hasReceivedFirstFrame: Boolean = false
    @Volatile
    private var isSdPlaybackMode: Boolean = false
    @Volatile
    private var awaitingKeyFrameForUseCount: Boolean = true
    @Volatile
    private var effectiveIsUtc: Boolean = device.isRegionUtcDefault
    @Volatile
    private var lastPlaybackTsReportMs: Long = 0L

    // SD timeline query state (5138 modern + 9031 4x6h chunked fallback)
    @Volatile
    private var preferLegacyEventList: Boolean = false
    @Volatile
    private var confirmedNewSdFile: Boolean = false
    private val sdQueryGen = AtomicInteger(0)
    private val sdStateLock = Any()
    private var sdAnsweredGen: Int = 0
    private var pendingSdDayRange: Pair<Long, Long> = 0L to 0L
    private var legacyQueryGen: Int = 0
    private var legacyChunksExpected: Int = 0
    private var legacyChunksReceived: Int = 0
    private val legacyAccumulated = mutableListOf<SdRecordSegment>()

    @Volatile
    private var noncePrefix: String = YiCrypto.genNonce(7)
    @Volatile
    private var deviceInfoRequested: Boolean = false
    private val cmdSeq = AtomicInteger(0)
    private val talkSeq = AtomicInteger(0)
    private val ioQueue = LinkedBlockingQueue<IoCtrlCommand>()
    private val talkAudioQueue = LinkedBlockingQueue<ByteArray>(32)
    private val threads = mutableListOf<Thread>()

    private val liveReorder = ReorderBuffer(maxQueueSize = 24)
    private val recordReorder = ReorderBuffer(maxQueueSize = 12)

    private data class IoCtrlCommand(val reqId: Int, val payload: ByteArray)

    private class ReorderBuffer(private val maxQueueSize: Int) {
        private val lock = Any()
        private var lastFrmNo: Int = -1
        private val queue = PriorityQueue<AvFrame>(32) { a, b ->
            val da = (a.frmNo - lastFrmNo) and 0xFFFF
            val db = (b.frmNo - lastFrmNo) and 0xFFFF
            da.compareTo(db)
        }

        fun reset() {
            synchronized(lock) {
                lastFrmNo = -1
                queue.clear()
            }
        }

        fun push(frame: AvFrame, emit: (AvFrame) -> Unit) {
            synchronized(lock) {
                if (frame.isIFrame) {
                    queue.clear()
                    lastFrmNo = frame.frmNo
                    emit(frame)
                    return
                }
                if (lastFrmNo < 0) return

                val expectedNext = (lastFrmNo + 1) and 0xFFFF
                if (frame.frmNo == expectedNext) {
                    lastFrmNo = frame.frmNo
                    emit(frame)
                    drainConsecutive(emit)
                    return
                }

                // Ignore duplicate or old frames behind lastFrmNo (within half-space)
                val forwardDelta = (frame.frmNo - lastFrmNo) and 0xFFFF
                if (forwardDelta == 0 || forwardDelta > 0x8000) return

                queue.add(frame)
                if (queue.size >= maxQueueSize) {
                    // Flush earliest queued frame so SD 1-min clip boundary jumps never stall playback
                    val earliest = queue.poll()
                    if (earliest != null) {
                        lastFrmNo = earliest.frmNo
                        emit(earliest)
                        drainConsecutive(emit)
                    }
                }
            }
        }

        private fun drainConsecutive(emit: (AvFrame) -> Unit) {
            while (queue.isNotEmpty()) {
                val head = queue.peek() ?: break
                val next = (lastFrmNo + 1) and 0xFFFF
                val delta = (head.frmNo - lastFrmNo) and 0xFFFF
                if (head.frmNo == next) {
                    queue.poll()
                    lastFrmNo = head.frmNo
                    emit(head)
                } else if (delta == 0 || delta > 0x8000) {
                    queue.poll()
                } else {
                    break
                }
            }
        }
    }

    override fun connect(forceRelayOverride: Boolean) {
        if (!running.compareAndSet(false, true)) return
        noncePrefix = YiCrypto.genNonce(7)
        deviceInfoRequested = false
        hasReceivedFirstFrame = false
        isSdPlaybackMode = false
        awaitingKeyFrameForUseCount = true
        needDetectHeaderVersion = true
        tnpHeaderVersion = 2
        firstCommandToResend = null
        isTalking = false
        preferLegacyEventList = false
        confirmedNewSdFile = false
        ioQueue.clear()
        talkAudioQueue.clear()
        liveReorder.reset()
        recordReorder.reset()

        val connectThread = Thread({
            try {
                listener.onStateChanged(StreamConnectionState.CONNECTING, context.getString(R.string.p2p_init_tnp))
                NativeLibLoader.ensureTnpInitialized(device.tnpServerString) { listener.onLog(it) }

                val useRelay = forceRelayOverride || device.forceRelay
                val connectMode = if (useRelay) 1 else 0
                val tryTime = if (useRelay) 15 else 4
                val flag = ((connectMode shl 7) or (tryTime shl 1) or 65).toByte()

                listener.onStateChanged(
                    StreamConnectionState.CONNECTING,
                    context.getString(if (useRelay) R.string.p2p_connect_relay else R.string.p2p_connect_p2p)
                )
                listener.onLog("TNP connect p2pid=${device.p2pId}, relay=$useRelay, wakeup=${device.wakeup}, flag=0x${(flag.toInt() and 0xFF).toString(16)}")

                val t0 = System.currentTimeMillis()
                val handle = if (device.wakeup) {
                    PPPP_APIs.PPPP_WakeUp_And_Connect(
                        device.p2pId,
                        flag,
                        0,
                        device.tnpServerString,
                        device.tnpDeviceLicenseKey
                    )
                } else {
                    PPPP_APIs.PPPP_Connect(
                        device.p2pId,
                        flag,
                        0,
                        device.tnpServerString,
                        device.tnpDeviceLicenseKey
                    )
                }
                val elapsed = (System.currentTimeMillis() - t0).toInt()
                listener.onLog("PPPP_Connect -> handle=$handle (${elapsed}ms)")

                if (!running.get()) {
                    if (handle >= 0) PPPP_APIs.PPPP_ForceClose(handle)
                    return@Thread
                }

                if (handle < 0) {
                    if (!useRelay && (handle == PPPP_APIs.ERROR_PPPP_TIME_OUT || handle == PPPP_APIs.ERROR_PPPP_NO_AVAILABLE_P2P_SERVER)) {
                        listener.onLog("P2P timed out ($handle), retrying via Relay...")
                        listener.onStateChanged(StreamConnectionState.CONNECTING, context.getString(R.string.p2p_timeout_trying_relay))
                        val relayFlag = ((1 shl 7) or (15 shl 1) or 65).toByte()
                        val relayHandle = PPPP_APIs.PPPP_Connect(
                            device.p2pId,
                            relayFlag,
                            0,
                            device.tnpServerString,
                            device.tnpDeviceLicenseKey
                        )
                        listener.onLog("PPPP_Connect(Relay) -> handle=$relayHandle")
                        if (relayHandle < 0) {
                            failWithError(explainPpppError(relayHandle))
                            return@Thread
                        }
                        sessionHandle = relayHandle
                    } else {
                        failWithError(explainPpppError(handle))
                        return@Thread
                    }
                } else {
                    sessionHandle = handle
                }

                val info = st_PPPP_Session()
                val chk = PPPP_APIs.PPPP_Check(sessionHandle, info)
                if (chk == 0) {
                    val modeName = when (info.mode) {
                        1 -> "Relay"
                        2 -> "TCP"
                        3 -> "SDEV"
                        else -> "P2P"
                    }
                    listener.onDiagnostics(
                        ConnectionDiagnostics(
                            transport = "TNP",
                            mode = modeName,
                            remoteIp = "${info.remoteIP}:${info.remotePort}",
                            connectTimeMs = info.connectTime.takeIf { it > 0 } ?: elapsed
                        )
                    )
                    listener.onLog("TNP Session Ready: mode=$modeName, remote=${info.remoteIP}:${info.remotePort}, time=${info.connectTime}ms")
                }

                listener.onStateChanged(StreamConnectionState.CONNECTED, context.getString(R.string.p2p_channel_open))
                startWorkerThreads()
                startLive(currentResolution)
            } catch (t: Throwable) {
                listener.onLog("TNP exception: ${t.message}")
                failWithError(context.getString(R.string.p2p_tnp_exception_fmt, t.message ?: t.javaClass.simpleName))
            }
        }, "TnpConnect")
        registerThread(connectThread)
        connectThread.start()
    }

    override fun startLive(resolution: Int) {
        currentResolution = resolution
        val wasSd = isSdPlaybackMode
        isSdPlaybackMode = false
        awaitingKeyFrameForUseCount = true
        liveReorder.reset()
        recordReorder.reset()

        if (wasSd) {
            sendStopRecordCommand()
        }
        val nextCount = incrementUseCount()
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_TNP_START_REALTIME,
            YiIoCtrl.buildTnpStartRealtime(nextCount, resolution)
        )
        if (audioEnabled) {
            enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_IPCAM_AUDIOSTART, ByteArray(8))
        }
    }

    override fun setResolution(resolution: Int) {
        currentResolution = resolution
        val nextCount = incrementUseCount()
        awaitingKeyFrameForUseCount = true
        liveReorder.reset()
        recordReorder.reset()
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_RESOLUTION,
            YiIoCtrl.buildSetResolution(resolution, nextCount, bigEndian = true)
        )
    }

    override fun setAudioEnabled(enabled: Boolean) {
        audioEnabled = enabled
        if (sessionHandle >= 0) {
            val op = if (enabled) YiIoCtrl.IOTYPE_USER_IPCAM_AUDIOSTART else YiIoCtrl.IOTYPE_USER_IPCAM_AUDIOSTOP
            enqueueIoCtrl(op, ByteArray(8))
        }
    }

    override fun requestDeviceInfo() {
        enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_IPCAM_DEVINFO_REQ, ByteArray(4))
    }

    override fun requestSdAvailableDays(daysBack: Int) {
        val nowSec = (System.currentTimeMillis() / 1000L).toInt()
        val startSec = (nowSec - daysBack.coerceIn(1, 60) * 86400)
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_GET_SD_INDEX_REQ,
            YiIoCtrl.buildTnpEpochRangeReq(startSec, nowSec, bigEndian = true)
        )
    }

    override fun requestP2pAlertEvents(startSec: Int, endSec: Int) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_GET_ALARM_EVENT_LIST_REQ,
            YiIoCtrl.buildTnpEpochRangeReq(startSec, endSec, bigEndian = true)
        )
    }

    override fun requestSdEvents(dayStartLocalMs: Long, dayEndLocalMs: Long) {
        val gen = sdQueryGen.incrementAndGet()
        synchronized(sdStateLock) {
            pendingSdDayRange = dayStartLocalMs to dayEndLocalMs
        }

        if (preferLegacyEventList) {
            startLegacyChunkedEventList(gen, dayStartLocalMs, dayEndLocalMs)
            return
        }

        val startSec = (dayStartLocalMs / 1000L).toInt()
        val endSec = ((dayEndLocalMs / 1000L) - 1L).toInt().coerceAtLeast(startSec + 1)
        listener.onLog("SD query(5138) gen=$gen range=$startSec..$endSec (isUtc=$effectiveIsUtc)")
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_GET_SD_FILE_REQ,
            YiIoCtrl.buildTnpEpochRangeReq(startSec, endSec, bigEndian = true)
        )

        // Fallback watchdog: if firmware ignores 5138 for 2.5s, fall back to 4x6h 9031 queries
        spawn("TnpSdFallback-$gen") {
            sleepQuietly(2500)
            if (!running.get()) return@spawn
            val shouldFallback = synchronized(sdStateLock) {
                sdQueryGen.get() == gen && sdAnsweredGen != gen && legacyQueryGen != gen
            }
            if (shouldFallback) {
                listener.onLog("SD query(5138) gen=$gen timed out, falling back to chunked 9031")
                startLegacyChunkedEventList(gen, dayStartLocalMs, dayEndLocalMs)
            }
        }
    }

    private fun startLegacyChunkedEventList(gen: Int, dayStartLocalMs: Long, dayEndLocalMs: Long) {
        synchronized(sdStateLock) {
            if (sdQueryGen.get() != gen || legacyQueryGen == gen) return
            legacyQueryGen = gen
            legacyChunksExpected = 4
            legacyChunksReceived = 0
            legacyAccumulated.clear()
        }
        val totalSpan = (dayEndLocalMs - dayStartLocalMs).coerceAtLeast(3_600_000L)
        val step = totalSpan / 4L
        listener.onLog("SD query(9031) gen=$gen splitting day into 4x6h chunks (isUtc=$effectiveIsUtc)")
        for (i in 0 until 4) {
            val s = dayStartLocalMs + i * step
            val e = if (i == 3) dayEndLocalMs else (dayStartLocalMs + (i + 1) * step - 1000L)
            enqueueIoCtrl(
                YiIoCtrl.IOTYPE_USER_IPCAM_TNP_EVENT_LIST_REQ,
                YiIoCtrl.buildEventListReq(s, e, bigEndian = true, isUtc = effectiveIsUtc)
            )
        }
        // Watchdog to deliver partial chunks if camera drops one chunk response
        spawn("TnpSdLegacyFlush-$gen") {
            sleepQuietly(4500)
            if (!running.get()) return@spawn
            val toDeliver: List<SdRecordSegment>? = synchronized(sdStateLock) {
                if (sdQueryGen.get() == gen && sdAnsweredGen != gen && legacyQueryGen == gen) {
                    sdAnsweredGen = gen
                    mergeAndDedupeSegments(legacyAccumulated, dayStartLocalMs, dayEndLocalMs)
                } else {
                    null
                }
            }
            if (toDeliver != null) {
                listener.onLog("SD query(9031) gen=$gen flushed ${toDeliver.size} segments after timeout")
                listener.onSdEvents(toDeliver)
            }
        }
    }

    override fun seekToSdRecord(targetLocalMs: Long) {
        val wasLive = !isSdPlaybackMode
        isSdPlaybackMode = true
        awaitingKeyFrameForUseCount = true
        lastPlaybackTsReportMs = 0L
        liveReorder.reset()
        recordReorder.reset()

        if (wasLive) {
            enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_IPCAM_STOP, ByteArray(8))
        }
        val nextCount = incrementUseCount()
        val deviceClockMs = YiTimeUtil.localToDeviceMs(targetLocalMs, effectiveIsUtc)
        listener.onLog("SD seek localMs=$targetLocalMs -> deviceClockMs=$deviceClockMs (isUtc=$effectiveIsUtc, useCount=$nextCount)")
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_TNP_START_RECORD,
            YiIoCtrl.buildTnpStartRecord(nextCount, currentResolution, deviceClockMs, bigEndian = true)
        )
        if (audioEnabled) {
            enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_IPCAM_AUDIOSTART, ByteArray(8))
        }
    }

    override fun setPlaybackSpeed(speed: Int) {
        val clamped = when {
            speed >= 4 -> 4
            speed >= 2 -> 2
            else -> 1
        }
        val nextCount = incrementUseCount()
        awaitingKeyFrameForUseCount = true
        recordReorder.reset()
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_RECORD_SPEED,
            YiIoCtrl.buildSetPlaySpeed(clamped, nextCount, bigEndian = true)
        )
    }

    // --- PTZ ---
    override fun ptzMove(direction: PtzDirection, speed: Int) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_PTZ_DIRECTION_CTRL,
            YiIoCtrl.buildPtzDirection(direction, speed, bigEndian = true)
        )
    }

    override fun ptzStop() {
        enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_PTZ_CTRL_STOP, ByteArray(4))
    }

    override fun ptzHome() {
        enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_PTZ_HOME, ByteArray(4))
    }

    override fun ptzAddPreset() {
        enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_PTZ_PRESET_ADD_REQ, ByteArray(4))
    }

    override fun ptzCallPreset(index: Int) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_PTZ_PRESET_CALL,
            YiByteOrder.intToBytes(index, bigEndian = true)
        )
    }

    override fun ptzDeletePreset(index: Int) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_PTZ_PRESET_DEL_REQ,
            YiByteOrder.intToBytes(index, bigEndian = true)
        )
    }

    override fun setMotionTracking(enabled: Boolean) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_PTZ_SET_MOTION_TRACK_REQ,
            YiByteOrder.intToBytes(if (enabled) 1 else 0, bigEndian = true)
        )
    }

    // --- Two-way Talkback ---
    override fun startTalking() {
        if (sessionHandle < 0) return
        talkAudioQueue.clear()
        talkSeq.set(0)
        isTalking = true
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SPEAKERSTART,
            YiByteOrder.intToBytes(0, bigEndian = true)
        )
    }

    override fun sendTalkAudio(adtsFrame: ByteArray) {
        if (!isTalking || sessionHandle < 0 || adtsFrame.isEmpty()) return
        if (talkAudioQueue.remainingCapacity() == 0) {
            talkAudioQueue.poll()
        }
        talkAudioQueue.offer(adtsFrame.copyOf())
    }

    override fun stopTalking() {
        val wasTalking = isTalking
        isTalking = false
        talkAudioQueue.clear()
        if (wasTalking && sessionHandle >= 0) {
            enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_IPCAM_SPEAKERSTOP, ByteArray(8))
        }
    }

    // --- Camera Settings ---
    override fun setCameraEnabled(enabled: Boolean) {
        // 0 = camera ON, 1 = camera OFF (sleep)
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_CLOSE_CAMERA_REQ,
            YiByteOrder.intToBytes(if (enabled) 0 else 1, bigEndian = true)
        )
    }

    override fun setLedEnabled(enabled: Boolean) {
        // 0 = LED ON, 1 = LED OFF
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_CLOSE_LIGHT_REQ,
            YiByteOrder.intToBytes(if (enabled) 0 else 1, bigEndian = true)
        )
    }

    override fun setImageFlip(flipped: Boolean) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_MIRROR_FLIP,
            YiByteOrder.intToBytes(if (flipped) 1 else 0, bigEndian = true)
        )
    }

    override fun setDayNightMode(mode: Int) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_DAYNIGHT_MODE,
            YiIoCtrl.buildDayNightMode(mode.coerceIn(1, 3), bigEndian = true)
        )
    }

    override fun setSpeakerVolume(volume: Int) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_SPEAKER_VOLUME,
            YiByteOrder.intToBytes(volume.coerceIn(0, 100), bigEndian = true)
        )
    }

    override fun setRecordMode(mode: Int) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_RECORD_MODE,
            YiIoCtrl.buildRecordMode(mode, bigEndian = true)
        )
    }

    override fun setLdcEnabled(enabled: Boolean) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_LDC,
            YiByteOrder.intToBytes(if (enabled) 1 else 0, bigEndian = true)
        )
    }

    override fun setMicEnabled(enabled: Boolean) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_MIC_VOLUME,
            YiIoCtrl.buildMicEnabled(enabled, bigEndian = true)
        )
    }

    override fun setMotionDetectionEnabled(enabled: Boolean) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_REQ,
            YiByteOrder.intToBytes(if (enabled) 1 else 0, bigEndian = true)
        )
    }

    override fun setHumanDetectionEnabled(enabled: Boolean) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_MODE,
            YiByteOrder.intToBytes(if (enabled) 1 else 0, bigEndian = true)
        )
    }

    override fun setAlarmSensitivity(level: Int) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_SENSITIVITY,
            YiIoCtrl.buildAlarmSensitivity(level, bigEndian = true)
        )
    }

    override fun setBabyCryingEnabled(enabled: Boolean) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_BABY_CRYING_MODE,
            YiIoCtrl.buildTwoStateFeature(enabled, bigEndian = true)
        )
    }

    override fun setAbnormalSoundEnabled(enabled: Boolean) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ABNORMAL_SOUND,
            YiIoCtrl.buildTwoStateFeature(enabled, bigEndian = true)
        )
    }

    override fun setAlarmRingEnabled(enabled: Boolean) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_ALARM_RING,
            YiIoCtrl.buildTwoStateFeature(enabled, bigEndian = true)
        )
    }

    override fun safeEjectSdCard() {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_TF_UMOUNT,
            YiByteOrder.intToBytes(0, bigEndian = true)
        )
    }

    override fun setWifiSwitchMode(mode: Int) {
        enqueueIoCtrl(
            YiIoCtrl.IOTYPE_USER_IPCAM_SET_WIFI_SWITCH,
            YiByteOrder.intToBytes(mode, bigEndian = true)
        )
    }

    override fun formatSdCard() {
        enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_IPCAM_SET_TF_FORMAT, ByteArray(4))
    }

    override fun rebootCamera() {
        enqueueIoCtrl(YiIoCtrl.IOTYPE_USER_IPCAM_REBOOT_PHONE_REQ, ByteArray(8))
        listener.onCommandFeedback(context.getString(R.string.p2p_reboot_sent))
    }

    override fun disconnect() {
        if (!running.getAndSet(false)) return
        isTalking = false
        val handle = sessionHandle
        sessionHandle = -1
        ioQueue.clear()
        talkAudioQueue.clear()
        synchronized(threads) {
            threads.forEach { it.interrupt() }
            threads.clear()
        }
        Thread({
            runCatching { PPPP_APIs.PPPP_Connect_Break(device.p2pId) }
            if (handle >= 0) {
                runCatching { PPPP_APIs.PPPP_ForceClose(handle) }
            }
            listener.onLog("TNP disconnected (handle=$handle)")
        }, "TnpClose").start()
        listener.onStateChanged(StreamConnectionState.DISCONNECTED, context.getString(R.string.p2p_disconnected))
    }

    private fun sendStopRecordCommand() {
        val op = if (device.isMediaEncrypted) {
            YiIoCtrl.IOTYPE_USER_IPCAM_RECORD_PLAYCONTROL2
        } else {
            YiIoCtrl.IOTYPE_USER_IPCAM_RECORD_PLAYCONTROL
        }
        enqueueIoCtrl(
            op,
            YiIoCtrl.buildPlayRecordControl(
                command = 1,
                deviceClockMillis = null,
                useCount = 0,
                bigEndian = true
            )
        )
    }

    private fun startWorkerThreads() {
        spawn("TnpSendIO") { runSendIoCtrl() }
        spawn("TnpSendAudio") { runSendTalkAudio() }
        spawn("TnpRecvIO") { runRecvChannel(0, 204_800) }
        spawn("TnpRecvAudio") { runRecvChannel(1, 16_384) }
        spawn("TnpRecvLiveI") { runRecvChannel(2, 1_048_576) }
        spawn("TnpRecvLiveP") { runRecvChannel(3, 524_288) }
        spawn("TnpRecvRecI") { runRecvChannel(4, 1_048_576) }
        spawn("TnpRecvRecP") { runRecvChannel(5, 524_288) }
        spawn("TnpRecvLiveNew") { runRecvChannel(6, 1_048_576) }
        spawn("TnpRecvRecNew") { runRecvChannel(7, 1_048_576) }
    }

    private fun runSendIoCtrl() {
        var sentFirstDetected = false
        while (running.get()) {
            val handle = sessionHandle
            if (handle < 0) {
                sleepQuietly(50)
                continue
            }
            val resend = firstCommandToResend
            if (!needDetectHeaderVersion && resend != null) {
                firstCommandToResend = null
                listener.onLog("Resending first command 0x${resend.reqId.toString(16)} with TNP header v$tnpHeaderVersion")
                sendSingleIoCtrl(handle, resend)
                continue
            }
            if (needDetectHeaderVersion && sentFirstDetected) {
                sleepQuietly(30)
                continue
            }
            val cmd = try {
                ioQueue.poll(100, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                break
            } ?: continue

            if (needDetectHeaderVersion) {
                firstCommandToResend = cmd
                sentFirstDetected = true
            }
            sendSingleIoCtrl(handle, cmd)
        }
    }

    private fun runSendTalkAudio() {
        while (running.get()) {
            val handle = sessionHandle
            if (handle < 0 || !isTalking) {
                sleepQuietly(60)
                continue
            }
            val payload = try {
                talkAudioQueue.poll(100, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                break
            } ?: continue

            if (!isTalking) continue
            if (tnpHeaderVersion >= 2 && device.isMediaEncrypted) {
                YiCrypto.encryptAudioFrameInPlace(payload, device.viewPassword)
            }
            val tnpHead = TnpHead(
                version = tnpHeaderVersion,
                ioType = TnpHead.IO_TYPE_AUDIO,
                abilityRet = 0,
                dataSize = TnpFrameHead.LEN + payload.size
            ).toBytes(bigEndian = true)
            val ts = talkSeq.incrementAndGet() * 20
            val frameHead = TnpFrameHead.buildAudioSendHeader(ts, bigEndian = true)
            val packet = ByteArray(TnpHead.LEN + TnpFrameHead.LEN + payload.size)
            System.arraycopy(tnpHead, 0, packet, 0, TnpHead.LEN)
            System.arraycopy(frameHead, 0, packet, TnpHead.LEN, TnpFrameHead.LEN)
            System.arraycopy(payload, 0, packet, TnpHead.LEN + TnpFrameHead.LEN, payload.size)

            val ret = PPPP_APIs.PPPP_Write(handle, 1.toByte(), packet, packet.size)
            if (ret < 0 && ret != PPPP_APIs.ERROR_PPPP_REMOTE_SITE_BUFFER_FULL && running.get()) {
                listener.onLog("TNP TX audio error=$ret")
            }
        }
    }

    private fun sendSingleIoCtrl(handle: Int, cmd: IoCtrlCommand) {
        val authUser: String
        val authPwd: String
        if (device.isMediaEncrypted) {
            authUser = noncePrefix + YiCrypto.genNonce(8)
            authPwd = YiCrypto.computeP2pAuthPassword(authUser, device.viewPassword)
        } else {
            authUser = "admin"
            authPwd = device.viewPassword
        }
        val seq = cmdSeq.incrementAndGet().toShort()
        val ioHead = TnpIoCtrlHead.buildSendHeader(
            commandType = cmd.reqId,
            commandNumber = seq,
            payloadSize = cmd.payload.size,
            authUserOrNonce = authUser,
            authPassword = authPwd,
            bigEndian = true
        )
        val tnpHead = TnpHead(
            version = tnpHeaderVersion,
            ioType = TnpHead.IO_TYPE_COMMAND,
            abilityRet = 0,
            dataSize = TnpIoCtrlHead.LEN + cmd.payload.size
        ).toBytes(bigEndian = true)

        val packet = ByteArray(TnpHead.LEN + TnpIoCtrlHead.LEN + cmd.payload.size)
        System.arraycopy(tnpHead, 0, packet, 0, TnpHead.LEN)
        System.arraycopy(ioHead, 0, packet, TnpHead.LEN, TnpIoCtrlHead.LEN)
        System.arraycopy(cmd.payload, 0, packet, TnpHead.LEN + TnpIoCtrlHead.LEN, cmd.payload.size)

        val ret = PPPP_APIs.PPPP_Write(handle, 0.toByte(), packet, packet.size)
        listener.onLog("TNP TX cmd=0x${cmd.reqId.toString(16)} len=${cmd.payload.size} v=$tnpHeaderVersion -> ret=$ret")
        if (ret < 0 && ret != PPPP_APIs.ERROR_PPPP_REMOTE_SITE_BUFFER_FULL && running.get()) {
            failWithError(context.getString(R.string.p2p_send_cmd_error_fmt, explainPpppError(ret)))
        }
    }

    private fun runRecvChannel(channel: Int, maxBufferSize: Int) {
        val headBuf = ByteArray(TnpHead.LEN)
        val bodyBuf = ByteArray(maxBufferSize)
        val tmpBuf = ByteArray(minOf(maxBufferSize, 65_536))
        val sizeHolder = IntArray(1)

        while (running.get()) {
            val handle = sessionHandle
            if (handle < 0) {
                sleepQuietly(50)
                continue
            }
            if (!readExact(handle, channel.toByte(), headBuf, TnpHead.LEN, tmpBuf, sizeHolder)) {
                continue
            }
            val head = TnpHead.parse(headBuf, bigEndian = true)

            if (channel == 0 && needDetectHeaderVersion) {
                needDetectHeaderVersion = false
                if (head.version != tnpHeaderVersion) {
                    listener.onLog("TNP header version negotiated: $tnpHeaderVersion -> ${head.version}")
                    tnpHeaderVersion = head.version
                    if (head.dataSize in 1..maxBufferSize) {
                        readExact(handle, channel.toByte(), bodyBuf, head.dataSize, tmpBuf, sizeHolder)
                    }
                    continue
                } else {
                    firstCommandToResend = null
                }
            }

            if (head.dataSize <= 0 || head.dataSize > maxBufferSize) {
                listener.onLog("TNP ch$channel invalid dataSize=${head.dataSize} (v=${head.version}, io=${head.ioType})")
                failWithError(context.getString(R.string.p2p_stream_desync_fmt, channel, head.dataSize))
                break
            }

            if (!readExact(handle, channel.toByte(), bodyBuf, head.dataSize, tmpBuf, sizeHolder)) {
                continue
            }

            when (channel) {
                0 -> handleIoCtrlResponse(bodyBuf, head.dataSize, head.ioType, head.abilityRet)
                1 -> handleAudioPacket(bodyBuf, head.dataSize, head.ioType)
                2, 3 -> handleVideoPacket(bodyBuf, head.dataSize, head.ioType, isRecordChannel = false, singleChannel = false)
                4, 5 -> handleVideoPacket(bodyBuf, head.dataSize, head.ioType, isRecordChannel = true, singleChannel = false)
                6 -> handleVideoPacket(bodyBuf, head.dataSize, head.ioType, isRecordChannel = false, singleChannel = true)
                7 -> handleVideoPacket(bodyBuf, head.dataSize, head.ioType, isRecordChannel = true, singleChannel = true)
            }
        }
    }

    private fun readExact(
        handle: Int,
        channel: Byte,
        dest: ByteArray,
        expected: Int,
        scratch: ByteArray,
        sizeHolder: IntArray
    ): Boolean {
        var total = 0
        var zeroRetries = 0
        while (total < expected && running.get()) {
            val remaining = expected - total
            val toRead = if (total == 0) remaining else minOf(remaining, scratch.size)
            sizeHolder[0] = toRead
            val target = if (total == 0) dest else scratch
            val ret = PPPP_APIs.PPPP_Read(handle, channel, target, sizeHolder, 2000)
            val got = sizeHolder[0]
            if (got > 0) {
                if (total > 0) {
                    System.arraycopy(scratch, 0, dest, total, got)
                }
                total += got
                zeroRetries = 0
            }
            if (ret < 0 && ret != PPPP_APIs.ERROR_PPPP_TIME_OUT && ret != PPPP_APIs.ERROR_PPPP_SESSION_CLOSED_CALLED) {
                if (running.get()) {
                    listener.onLog("PPPP_Read ch$channel error=$ret")
                    failWithError(explainPpppError(ret))
                }
                return false
            }
            if (got == 0) {
                zeroRetries++
                if (total == 0) return false
                if (zeroRetries > 20) return false
                sleepQuietly(100)
            }
        }
        return total == expected
    }

    private fun handleIoCtrlResponse(buf: ByteArray, totalSize: Int, ioType: Byte, abilityRet: Byte) {
        if (ioType != TnpHead.IO_TYPE_COMMAND || totalSize < TnpIoCtrlHead.LEN) return
        val ioHead = TnpIoCtrlHead.parse(buf, bigEndian = true)
        val payloadLen = totalSize - TnpIoCtrlHead.LEN - ioHead.exHeaderSize
        if (payloadLen < 0) return
        val payload = ByteArray(payloadLen)
        if (payloadLen > 0) {
            System.arraycopy(buf, TnpIoCtrlHead.LEN, payload, 0, payloadLen)
        }
        listener.onLog("TNP RX cmd=0x${ioHead.commandType.toString(16)} auth=${ioHead.authResult} ab=$abilityRet len=$payloadLen")

        if (ioHead.authResult == 1 || ioHead.authResult == 2) {
            listener.onPasswordInvalid()
            failWithError(context.getString(R.string.p2p_wrong_password_auth_fmt, ioHead.authResult))
            return
        }
        if (ioHead.authResult == 4) {
            listener.onLog("TNP authResult=4 (nonce reset), refreshing noncePrefix")
            noncePrefix = YiCrypto.genNonce(7)
            return
        }
        if (ioHead.authResult != 0) {
            return
        }
        if (!deviceInfoRequested) {
            deviceInfoRequested = true
            requestDeviceInfo()
        }

        when (ioHead.commandType) {
            YiIoCtrl.IOTYPE_USER_IPCAM_DEVINFO_RESP -> {
                val info = YiIoCtrl.parseDeviceInfoResp(payload, bigEndian = true, defaultIsUtc = device.isRegionUtcDefault)
                if (info != null) {
                    effectiveIsUtc = info.isUtc
                    listener.onLog("DEVINFO: hw=${info.hardwareVersion} if=${info.interfaceVersion} isUtc=${info.isUtc} tf=${info.tfStatus} (${info.sdFreeMb}/${info.sdTotalMb}MB) camOff=${info.cameraOff} ledOff=${info.ledOff} flip=${info.flipped} ir=${info.dayNightMode} presets=${info.presets}")
                    listener.onDeviceInfo(info)
                    if (info.presets.isNotEmpty()) {
                        listener.onPresetsUpdated(info.presets)
                    }
                }
            }

            YiIoCtrl.IOTYPE_GET_SD_INDEX_RESP -> {
                if (abilityRet != 1.toByte()) {
                    val days = YiIoCtrl.parseTnpSdIndexResp(payload, bigEndian = true)
                    listener.onLog("SD index days received: ${days.size}")
                    listener.onSdAvailableDays(days)
                }
            }

            YiIoCtrl.IOTYPE_GET_SD_FILE_RESP -> {
                val curGen = sdQueryGen.get()
                if (abilityRet == 1.toByte()) {
                    preferLegacyEventList = true
                    val range = synchronized(sdStateLock) { pendingSdDayRange }
                    listener.onLog("SD 5139 unsupported (abilityRet=1), switching to chunked 9031")
                    startLegacyChunkedEventList(curGen, range.first, range.second)
                    return
                }
                val parsed = YiIoCtrl.parseTnpEventListResp(payload, bigEndian = true, isUtc = effectiveIsUtc)
                listener.onLog("SD 5139 received: ${parsed.size} segments (gen=$curGen)")
                if (parsed.isNotEmpty()) {
                    confirmedNewSdFile = true
                    val range = synchronized(sdStateLock) {
                        sdAnsweredGen = curGen
                        pendingSdDayRange
                    }
                    listener.onSdEvents(mergeAndDedupeSegments(parsed, range.first, range.second))
                } else if (!confirmedNewSdFile) {
                    val range = synchronized(sdStateLock) { pendingSdDayRange }
                    listener.onLog("SD 5139 empty before confirmation, verifying via chunked 9031")
                    startLegacyChunkedEventList(curGen, range.first, range.second)
                } else {
                    synchronized(sdStateLock) { sdAnsweredGen = curGen }
                    listener.onSdEvents(emptyList())
                }
            }

            YiIoCtrl.IOTYPE_USER_IPCAM_TNP_EVENT_LIST_RESP -> {
                val parsed = YiIoCtrl.parseTnpEventListResp(payload, bigEndian = true, isUtc = effectiveIsUtc)
                val curGen = sdQueryGen.get()
                val ready: List<SdRecordSegment>? = synchronized(sdStateLock) {
                    if (legacyQueryGen != curGen) {
                        // Direct unchunked response
                        mergeAndDedupeSegments(parsed, pendingSdDayRange.first, pendingSdDayRange.second)
                    } else {
                        legacyAccumulated.addAll(parsed)
                        legacyChunksReceived++
                        if (parsed.isNotEmpty() && !confirmedNewSdFile) {
                            preferLegacyEventList = true
                        }
                        if (legacyChunksReceived >= legacyChunksExpected) {
                            sdAnsweredGen = curGen
                            mergeAndDedupeSegments(legacyAccumulated, pendingSdDayRange.first, pendingSdDayRange.second)
                        } else {
                            null
                        }
                    }
                }
                listener.onLog("SD 9032 chunk: +${parsed.size} segments (total ready=${ready?.size ?: -1})")
                if (ready != null) {
                    listener.onSdEvents(ready)
                }
            }

            YiIoCtrl.IOTYPE_USER_PTZ_PRESET_ADD_RESP,
            YiIoCtrl.IOTYPE_USER_PTZ_PRESET_DEL_RESP -> {
                val presets = YiIoCtrl.parsePtzPresetsResp(payload, bigEndian = true)
                listener.onPresetsUpdated(presets)
                requestDeviceInfo()
            }

            YiIoCtrl.IOTYPE_USER_IPCAM_GET_ALARM_EVENT_LIST_RESP -> {
                if (abilityRet != 1.toByte()) {
                    val events = YiIoCtrl.parseTnpAlertEventsResp(payload, device.uid, bigEndian = true)
                    listener.onLog("P2P alert events received: ${events.size}")
                    listener.onP2pAlertEvents(events)
                }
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
                val updated = YiIoCtrl.parseDeviceInfoResp(payload, bigEndian = true, defaultIsUtc = device.isRegionUtcDefault)
                if (updated != null) {
                    effectiveIsUtc = updated.isUtc
                    listener.onDeviceInfo(updated)
                } else {
                    requestDeviceInfo()
                }
            }

            YiIoCtrl.IOTYPE_USER_IPCAM_SET_TF_UMOUNT_RESP -> {
                listener.onCommandFeedback(context.getString(R.string.p2p_sd_ejected))
                val updated = YiIoCtrl.parseDeviceInfoResp(payload, bigEndian = true, defaultIsUtc = device.isRegionUtcDefault)
                if (updated != null) listener.onDeviceInfo(updated) else requestDeviceInfo()
            }

            YiIoCtrl.IOTYPE_USER_IPCAM_SET_TF_FORMAT_RESP -> {
                listener.onCommandFeedback(context.getString(R.string.p2p_sd_format_started))
                requestDeviceInfo()
            }

            YiIoCtrl.IOTYPE_USER_IPCAM_TNP_KICK_RESP -> {
                val reason = if (payload.isNotEmpty()) payload[0].toInt() else 0
                failWithError(
                    context.getString(
                        if (reason == 1) R.string.p2p_max_sessions else R.string.p2p_camera_closed_session
                    )
                )
            }
        }
    }

    private fun mergeAndDedupeSegments(
        raw: List<SdRecordSegment>,
        dayStartMs: Long,
        dayEndMs: Long
    ): List<SdRecordSegment> {
        if (raw.isEmpty()) return emptyList()
        val deduped = LinkedHashMap<Long, SdRecordSegment>()
        for (seg in raw) {
            val key = seg.startTimeMs / 1000L
            val existing = deduped[key]
            if (existing == null || seg.durationSec > existing.durationSec) {
                deduped[key] = seg
            }
        }
        val all = deduped.values.sortedByDescending { it.startTimeMs }
        if (dayStartMs <= 0L || dayEndMs <= dayStartMs) return all
        val filtered = all.filter { it.endTimeMs >= dayStartMs && it.startTimeMs <= dayEndMs }
        return if (filtered.isNotEmpty()) filtered else all
    }

    private fun handleAudioPacket(buf: ByteArray, totalSize: Int, ioType: Byte) {
        if (!audioEnabled || ioType != TnpHead.IO_TYPE_AUDIO) return
        val frame = AvFrame.parseTnp(buf, totalSize, bigEndian = true) ?: return
        if (tnpHeaderVersion >= 2 && device.isMediaEncrypted) {
            YiCrypto.decryptAudioFrameInPlace(frame.data, device.viewPassword)
        }
        listener.onAudioFrame(frame)
    }

    private fun handleVideoPacket(
        buf: ByteArray,
        totalSize: Int,
        ioType: Byte,
        isRecordChannel: Boolean,
        singleChannel: Boolean
    ) {
        if (ioType != TnpHead.IO_TYPE_VIDEO) return
        // Strictly isolate Live channels (2,3,6) from SD Record channels (4,5,7)
        if (isSdPlaybackMode != isRecordChannel) return

        val frame = AvFrame.parseTnp(buf, totalSize, bigEndian = true) ?: return
        if (frame.useCount != useCount) return

        if (awaitingKeyFrameForUseCount) {
            if (!frame.isIFrame) return
            awaitingKeyFrameForUseCount = false
        }

        if (device.isMediaEncrypted && frame.isIFrame) {
            YiCrypto.decryptVideoIFrameInPlace(frame.data, device.viewPassword)
        }
        if (!hasReceivedFirstFrame) {
            hasReceivedFirstFrame = true
            listener.onStateChanged(StreamConnectionState.STREAMING, context.getString(R.string.p2p_streaming))
            listener.onLog("First video frame: ${frame.videoWidth}x${frame.videoHeight}, codec=${frame.codecId}, I=${frame.isIFrame}, live=${frame.isLive}, singleCh=$singleChannel")
        }

        val emitFrame: (AvFrame) -> Unit = { ready ->
            if (isSdPlaybackMode && ready.timestampSec > 1_500_000_000) {
                val now = System.currentTimeMillis()
                if (now - lastPlaybackTsReportMs >= 800L) {
                    lastPlaybackTsReportMs = now
                    listener.onPlaybackTimestamp(ready.timestampSec.toLong() * 1000L)
                }
            }
            listener.onVideoFrame(ready)
        }

        if (singleChannel) {
            emitFrame(frame)
            return
        }

        val buffer = if (isRecordChannel) recordReorder else liveReorder
        buffer.push(frame, emitFrame)
    }

    private fun enqueueIoCtrl(reqId: Int, payload: ByteArray) {
        ioQueue.offer(IoCtrlCommand(reqId, payload))
    }

    private fun incrementUseCount(): Byte {
        useCount = ((useCount.toInt() + 1) and 0x7F).toByte()
        if (useCount == 0.toByte()) useCount = 1
        return useCount
    }

    private fun failWithError(message: String) {
        if (!running.getAndSet(false)) return
        isTalking = false
        val handle = sessionHandle
        sessionHandle = -1
        if (handle >= 0) {
            Thread({ runCatching { PPPP_APIs.PPPP_ForceClose(handle) } }, "TnpErrClose").start()
        }
        listener.onStateChanged(StreamConnectionState.ERROR, message)
    }

    private fun spawn(name: String, block: () -> Unit) {
        val t = Thread(block, name)
        registerThread(t)
        t.start()
    }

    private fun registerThread(t: Thread) {
        synchronized(threads) {
            threads.add(t)
        }
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }

    private fun explainPpppError(code: Int): String = when (code) {
        PPPP_APIs.ERROR_PPPP_DEVICE_NOT_ONLINE -> context.getString(R.string.p2p_err_offline, code)
        PPPP_APIs.ERROR_PPPP_TIME_OUT -> context.getString(R.string.p2p_err_timeout, code)
        PPPP_APIs.ERROR_PPPP_DEVICE_MAX_SESSION, PPPP_APIs.ERROR_PPPP_MAX_SESSION ->
            context.getString(R.string.p2p_err_max_sessions_fmt, code)
        PPPP_APIs.ERROR_PPPP_SESSION_CLOSED_REMOTE -> context.getString(R.string.p2p_err_closed_remote, code)
        PPPP_APIs.ERROR_PPPP_SESSION_CLOSED_TIMEOUT -> context.getString(R.string.p2p_err_closed_timeout, code)
        PPPP_APIs.ERROR_PPPP_NO_RELAY_SERVER_AVAILABLE, PPPP_APIs.ERROR_PPPP_NO_AVAILABLE_P2P_SERVER ->
            context.getString(R.string.p2p_err_server_unavailable, code)
        else -> context.getString(R.string.p2p_err_generic_tnp_fmt, code)
    }
}
