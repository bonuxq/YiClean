package com.bonux.yihome.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.ControlCamera
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.bonux.yihome.R
import com.bonux.yihome.cloud.CameraAlertEvent
import com.bonux.yihome.cloud.CameraAlertType
import com.bonux.yihome.cloud.CameraDeviceInfo
import com.bonux.yihome.cloud.YiDevice
import com.bonux.yihome.media.AudioDecoder
import com.bonux.yihome.media.Mp4ClipRecorder
import com.bonux.yihome.media.SnapshotSaver
import com.bonux.yihome.media.TalkbackEncoder
import com.bonux.yihome.media.VideoDecoder
import com.bonux.yihome.media.VideoStats
import com.bonux.yihome.p2p.AvFrame
import com.bonux.yihome.p2p.CameraStreamClient
import com.bonux.yihome.p2p.CameraStreamListener
import com.bonux.yihome.p2p.ConnectionDiagnostics
import com.bonux.yihome.p2p.SdRecordSegment
import com.bonux.yihome.p2p.StreamConnectionState
import com.bonux.yihome.p2p.YiIoCtrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class ArchiveTab {
    SD_RECORDINGS,
    ALERTS
}

@Composable
fun CameraPlayerScreen(
    device: YiDevice,
    allDevices: List<YiDevice> = emptyList(),
    isRefreshingPassword: Boolean = false,
    feedbackMessage: String? = null,
    onConsumeFeedback: () -> Unit = {},
    onBack: () -> Unit,
    onSwitchDevice: (YiDevice) -> Unit = {},
    onPasswordInvalid: () -> Unit,
    onFetchCloudAlerts: suspend (uid: String, daysBack: Int) -> List<CameraAlertEvent> = { _, _ -> emptyList() },
    onRenameDevice: () -> Unit = {},
    onManagePin: () -> Unit = {},
    onSwitchWifi: () -> Unit = {},
    onShareDevice: () -> Unit = {},
    onUnbindDevice: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(feedbackMessage) {
        if (!feedbackMessage.isNullOrBlank()) {
            snackbarHostState.showSnackbar(feedbackMessage)
            onConsumeFeedback()
        }
    }

    var connectionState by remember { mutableStateOf(StreamConnectionState.CONNECTING) }
    var statusMessage by remember { mutableStateOf(context.getString(R.string.p2p_connecting)) }
    var diagnostics by remember { mutableStateOf(ConnectionDiagnostics(transport = device.transportType.label)) }
    var videoStats by remember { mutableStateOf(VideoStats()) }
    var deviceInfo by remember { mutableStateOf<CameraDeviceInfo?>(null) }
    var ptzPresets by remember { mutableStateOf<List<Int>>(emptyList()) }
    var motionTracking by remember { mutableStateOf(false) }

    var isHd by remember { mutableStateOf(true) }
    var isAudioOn by remember { mutableStateOf(false) }
    var isTalking by remember { mutableStateOf(false) }
    var isRecordingMp4 by remember { mutableStateOf(false) }
    var recElapsedSec by remember { mutableIntStateOf(0) }
    var isLiveMode by remember { mutableStateOf(true) }
    var playbackSpeed by remember { mutableIntStateOf(1) }
    var activePlaybackTimeMs by remember { mutableLongStateOf(0L) }
    var isFullscreen by remember { mutableStateOf(false) }
    var showPtzPanel by remember { mutableStateOf(device.likelySupportsPtz) }
    var showSettings by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showCameraSwitcher by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(ArchiveTab.SD_RECORDINGS) }

    // SD timeline state (30 days + available days index + interactive scrubber)
    var selectedDayOffset by remember { mutableIntStateOf(0) }
    var isLoadingSd by remember { mutableStateOf(false) }
    var sdRequestedInitial by remember { mutableStateOf(false) }
    var sdSegments by remember { mutableStateOf<List<SdRecordSegment>>(emptyList()) }
    var sdAvailableDayKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var scrubPreviewTimeMs by remember { mutableStateOf<Long?>(null) }

    // Alerts state (cloud + P2P microSD events merged)
    var isLoadingAlerts by remember { mutableStateOf(false) }
    var cloudAlerts by remember(device.uid) { mutableStateOf<List<CameraAlertEvent>>(emptyList()) }
    var p2pAlerts by remember(device.uid) { mutableStateOf<List<CameraAlertEvent>>(emptyList()) }
    val mergedAlerts = remember(cloudAlerts, p2pAlerts) {
        mergeAlertEvents(cloudAlerts, p2pAlerts)
    }

    // Pinch-to-zoom state
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    val logs = remember { mutableStateListOf<String>() }
    fun pushLog(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        scope.launch(Dispatchers.Main) {
            logs.add("[$ts] $msg")
            if (logs.size > 120) logs.removeAt(0)
        }
    }

    val textureViewRef = remember { mutableStateOf<TextureView?>(null) }
    val surfaceRef = remember { mutableStateOf<Surface?>(null) }
    val mp4RecorderRef = remember { mutableStateOf<Mp4ClipRecorder?>(null) }

    val videoDecoder = remember(device.uid) {
        VideoDecoder(
            onStats = { stats ->
                scope.launch(Dispatchers.Main) { videoStats = stats }
            },
            onLog = { pushLog(it) }
        )
    }

    val audioDecoder = remember(device.uid) {
        AudioDecoder(onLog = { pushLog(it) })
    }

    val dayKeyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }

    val streamClient = remember(device.uid, device.viewPassword, device.reconnectNonce) {
        CameraStreamClient.create(
            context = context,
            device = device,
            listener = object : CameraStreamListener {
                override fun onStateChanged(state: StreamConnectionState, message: String) {
                    scope.launch(Dispatchers.Main) {
                        connectionState = state
                        if (message.isNotBlank()) statusMessage = message
                    }
                }

                override fun onDiagnostics(info: ConnectionDiagnostics) {
                    scope.launch(Dispatchers.Main) { diagnostics = info }
                }

                override fun onVideoFrame(frame: AvFrame) {
                    mp4RecorderRef.value?.writeVideoFrame(frame)
                    videoDecoder.enqueue(frame)
                }

                override fun onAudioFrame(frame: AvFrame) {
                    if (isAudioOn) {
                        audioDecoder.enqueue(frame)
                    }
                }

                override fun onSdEvents(segments: List<SdRecordSegment>) {
                    scope.launch(Dispatchers.Main) {
                        isLoadingSd = false
                        sdSegments = segments.sortedByDescending { it.startTimeMs }
                    }
                }

                override fun onSdAvailableDays(dayStartMillis: List<Long>) {
                    scope.launch(Dispatchers.Main) {
                        val keys = dayStartMillis.map { dayKeyFmt.format(Date(it)) }.toSet()
                        sdAvailableDayKeys = keys
                    }
                }

                override fun onP2pAlertEvents(events: List<CameraAlertEvent>) {
                    scope.launch(Dispatchers.Main) {
                        p2pAlerts = events
                    }
                }

                override fun onDeviceInfo(info: CameraDeviceInfo) {
                    scope.launch(Dispatchers.Main) {
                        deviceInfo = info
                        motionTracking = info.motionTracking
                        if (info.presets.isNotEmpty()) {
                            ptzPresets = info.presets
                        }
                        if (info.hasPtzSection && !showPtzPanel && device.likelySupportsPtz) {
                            showPtzPanel = true
                        }
                    }
                }

                override fun onPresetsUpdated(presets: List<Int>) {
                    scope.launch(Dispatchers.Main) {
                        ptzPresets = presets
                    }
                }

                override fun onPlaybackTimestamp(localTimeMs: Long) {
                    scope.launch(Dispatchers.Main) {
                        if (!isLiveMode && scrubPreviewTimeMs == null) {
                            activePlaybackTimeMs = localTimeMs
                        }
                    }
                }

                override fun onCommandFeedback(message: String) {
                    scope.launch(Dispatchers.Main) {
                        snackbarHostState.showSnackbar(message)
                    }
                }

                override fun onPasswordInvalid() {
                    scope.launch(Dispatchers.Main) { onPasswordInvalid() }
                }

                override fun onLog(line: String) {
                    pushLog(line)
                }
            }
        )
    }

    val talkbackEncoder = remember(device.uid, streamClient) {
        TalkbackEncoder(
            context = context,
            onEncodedAacFrame = { adts -> streamClient.sendTalkAudio(adts) },
            onError = { err ->
                scope.launch(Dispatchers.Main) {
                    isTalking = false
                    streamClient.stopTalking()
                    snackbarHostState.showSnackbar(err)
                }
            },
            onLog = { pushLog(it) }
        )
    }

    fun startTalkbackNow() {
        isTalking = true
        streamClient.startTalking()
        talkbackEncoder.start()
    }

    fun stopTalkbackNow() {
        if (!isTalking) return
        isTalking = false
        talkbackEncoder.stop()
        streamClient.stopTalking()
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startTalkbackNow()
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.player_mic_permission_needed))
            }
        }
    }

    fun toggleTalkback() {
        if (isTalking) {
            stopTalkbackNow()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                startTalkbackNow()
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    fun toggleMp4Recording() {
        if (!isRecordingMp4) {
            val rec = Mp4ClipRecorder(context, device.name, onLog = { pushLog(it) })
            rec.start()
            mp4RecorderRef.value = rec
            isRecordingMp4 = true
            recElapsedSec = 0
        } else {
            val rec = mp4RecorderRef.value
            mp4RecorderRef.value = null
            isRecordingMp4 = false
            if (rec != null) {
                scope.launch {
                    val result = withContext(Dispatchers.IO) { rec.stopAndSave() }
                    val msg = result.fold(
                        onSuccess = { context.getString(R.string.player_video_saved, it) },
                        onFailure = { context.getString(R.string.player_video_not_saved, it.message.orEmpty()) }
                    )
                    snackbarHostState.showSnackbar(msg)
                }
            }
        }
    }

    fun requestDaySdEvents(dayOffset: Int) {
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -dayOffset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = cal.timeInMillis
        val endMs = startMs + 24L * 3600L * 1000L
        isLoadingSd = true
        sdSegments = emptyList()
        streamClient.requestSdEvents(startMs, endMs)
    }

    fun refreshAlerts() {
        isLoadingAlerts = true
        val nowSec = (System.currentTimeMillis() / 1000L).toInt()
        val weekAgoSec = nowSec - 7 * 86_400
        streamClient.requestP2pAlertEvents(weekAgoSec, nowSec)
        scope.launch {
            val fetched = onFetchCloudAlerts(device.uid, 7)
            cloudAlerts = fetched
            isLoadingAlerts = false
        }
    }

    fun seekToSdTime(targetMs: Long) {
        isLiveMode = false
        playbackSpeed = 1
        activePlaybackTimeMs = targetMs
        videoDecoder.resetStream()
        streamClient.seekToSdRecord(targetMs)
    }

    fun reconnect(forceRelay: Boolean = false) {
        stopTalkbackNow()
        isLiveMode = true
        playbackSpeed = 1
        activePlaybackTimeMs = 0L
        sdRequestedInitial = false
        videoDecoder.resetStream()
        streamClient.disconnect()
        streamClient.connect(forceRelayOverride = forceRelay)
    }

    LaunchedEffect(isRecordingMp4) {
        while (isRecordingMp4) {
            delay(1000L)
            recElapsedSec++
        }
    }

    DisposableEffect(device.uid, device.viewPassword, device.reconnectNonce) {
        sdRequestedInitial = false
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        videoDecoder.start()
        audioDecoder.start()
        streamClient.connect(forceRelayOverride = false)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.let { setImmersiveMode(it, false) }
            talkbackEncoder.stop()
            mp4RecorderRef.value?.let { rec ->
                mp4RecorderRef.value = null
                Thread { rec.stopAndSave() }.start()
            }
            streamClient.disconnect()
            videoDecoder.stop()
            audioDecoder.stop()
            surfaceRef.value?.release()
            surfaceRef.value = null
        }
    }

    LaunchedEffect(connectionState) {
        if (connectionState == StreamConnectionState.STREAMING && !sdRequestedInitial) {
            sdRequestedInitial = true
            if (deviceInfo == null) {
                streamClient.requestDeviceInfo()
            }
            streamClient.requestSdAvailableDays(30)
            requestDaySdEvents(selectedDayOffset)
            refreshAlerts()
        }
    }

    LaunchedEffect(isFullscreen) {
        activity?.let { act ->
            act.requestedOrientation = if (isFullscreen) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            setImmersiveMode(act, isFullscreen)
        }
    }

    BackHandler {
        if (isFullscreen) {
            isFullscreen = false
        } else {
            onBack()
        }
    }

    val videoAspectRatio = remember(videoStats.width, videoStats.height) {
        if (videoStats.width > 0 && videoStats.height > 0) {
            (videoStats.width.toFloat() / videoStats.height.toFloat()).coerceIn(1.2f, 2.4f)
        } else {
            16f / 9f
        }
    }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    val videoCanvas: @Composable (Modifier) -> Unit = { mod ->
        Box(
            modifier = mod
                .background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (zoomScale * zoom).coerceIn(1f, 4f)
                        zoomScale = newScale
                        panOffset = if (newScale > 1f) {
                            Offset(
                                x = (panOffset.x + pan.x).coerceIn(-600f * (newScale - 1f), 600f * (newScale - 1f)),
                                y = (panOffset.y + pan.y).coerceIn(-400f * (newScale - 1f), 400f * (newScale - 1f))
                            )
                        } else {
                            Offset.Zero
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (zoomScale > 1.05f) {
                                zoomScale = 1f
                                panOffset = Offset.Zero
                            } else {
                                zoomScale = 2.2f
                            }
                        }
                    )
                }
        ) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        isOpaque = true
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                surfaceRef.value?.release()
                                val s = Surface(st)
                                surfaceRef.value = s
                                videoDecoder.setSurface(s)
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                            }

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                videoDecoder.setSurface(null)
                                surfaceRef.value?.release()
                                surfaceRef.value = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                            }
                        }
                        textureViewRef.value = this
                    }
                },
                modifier = Modifier
                    .align(Alignment.Center)
                    .then(
                        if (isFullscreen) {
                            Modifier.fillMaxHeight().aspectRatio(videoAspectRatio)
                        } else {
                            Modifier.fillMaxWidth().aspectRatio(videoAspectRatio)
                        }
                    )
                    .graphicsLayer(
                        scaleX = zoomScale,
                        scaleY = zoomScale,
                        translationX = panOffset.x,
                        translationY = panOffset.y
                    )
            )

            // Top overlay: live/SD badge, REC indicator, telemetry, fullscreen
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isFullscreen) {
                        IconButton(
                            onClick = { isFullscreen = false },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.player_exit_fullscreen),
                                tint = Color.White
                            )
                        }
                    }

                    val badgeText = when {
                        isLiveMode -> stringResource(R.string.ctrl_live)
                        activePlaybackTimeMs > 0L -> "SD ${timeFmt.format(Date(activePlaybackTimeMs))}"
                        else -> "SD"
                    }

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isLiveMode) YiColors.Online.copy(alpha = 0.22f) else YiColors.AccentDim
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isLiveMode) YiColors.Online else YiColors.Accent)
                            )
                            Text(
                                text = badgeText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            if (!isLiveMode && playbackSpeed > 1) {
                                Text(
                                    text = "${playbackSpeed}x",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = YiColors.Warning
                                )
                            }
                        }
                    }

                    if (isRecordingMp4) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = YiColors.Danger.copy(alpha = 0.85f)
                        ) {
                            Text(
                                text = "REC ${formatRecClock(recElapsedSec)}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }

                    if (isTalking) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = YiColors.Accent.copy(alpha = 0.85f)
                        ) {
                            Text(
                                text = "MIC",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.Black,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (videoStats.width > 0) {
                        Text(
                            text = "${videoStats.width}×${videoStats.height} · ${videoStats.codecLabel} · ${videoStats.fps}fps",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                    IconButton(
                        onClick = { isFullscreen = !isFullscreen },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                            contentDescription = stringResource(R.string.player_fullscreen),
                            tint = Color.White
                        )
                    }
                }
            }

            // Loading / error overlay
            if (connectionState != StreamConnectionState.STREAMING || isRefreshingPassword) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(20.dp)
                    ) {
                        if (isRefreshingPassword ||
                            connectionState == StreamConnectionState.CONNECTING ||
                            connectionState == StreamConnectionState.CONNECTED
                        ) {
                            CircularProgressIndicator(color = YiColors.Accent, strokeWidth = 3.dp)
                        }
                        Text(
                            text = if (isRefreshingPassword) {
                                stringResource(R.string.p2p_refreshing_password)
                            } else {
                                statusMessage
                            },
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (!isRefreshingPassword && (
                                connectionState == StreamConnectionState.ERROR ||
                                    connectionState == StreamConnectionState.DISCONNECTED
                            )
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = { reconnect(forceRelay = false) }) {
                                    Text(stringResource(R.string.action_retry))
                                }
                                Button(
                                    onClick = { reconnect(forceRelay = true) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = YiColors.SurfaceElevated,
                                        contentColor = YiColors.TextPrimary
                                    )
                                ) {
                                    Text(stringResource(R.string.player_via_relay))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isFullscreen) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            videoCanvas(Modifier.fillMaxSize())
        }
    } else {
        Scaffold(
            containerColor = YiColors.Background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            modifier = Modifier.systemBarsPadding()
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                // Compact Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = YiColors.TextPrimary
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        val canSwitch = allDevices.size > 1
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .then(
                                    if (canSwitch) Modifier.clickable { showCameraSwitcher = true } else Modifier
                                )
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = device.name,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = YiColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (canSwitch) {
                                    Icon(
                                        imageVector = Icons.Filled.ArrowDropDown,
                                        contentDescription = stringResource(R.string.player_switch_camera),
                                        tint = YiColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = buildString {
                                    append(device.model.ifBlank { device.showDid })
                                    if (diagnostics.mode.isNotBlank()) append(" · ${diagnostics.transport} ${diagnostics.mode}")
                                },
                                fontSize = 11.sp,
                                color = YiColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (canSwitch) {
                            DropdownMenu(
                                expanded = showCameraSwitcher,
                                onDismissRequest = { showCameraSwitcher = false },
                                containerColor = YiColors.SurfaceElevated
                            ) {
                                allDevices.forEach { other ->
                                    val isCurrent = other.uid == device.uid
                                    DropdownMenuItem(
                                        text = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(if (other.online) YiColors.Online else YiColors.Offline)
                                                )
                                                Text(
                                                    text = other.name,
                                                    color = if (isCurrent) YiColors.Accent else YiColors.TextPrimary,
                                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        },
                                        onClick = {
                                            showCameraSwitcher = false
                                            if (!isCurrent) onSwitchDevice(other)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.player_settings),
                            tint = YiColors.TextPrimary
                        )
                    }
                    IconButton(onClick = { reconnect(forceRelay = false) }) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.player_reconnect),
                            tint = YiColors.TextPrimary
                        )
                    }
                    IconButton(onClick = { showDiagnostics = true }) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = stringResource(R.string.player_diagnostics),
                            tint = YiColors.TextSecondary
                        )
                    }
                }

                // Video Player Area
                videoCanvas(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                )

                // Full Parity Control Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(YiColors.Surface)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ControlPill(
                        label = stringResource(R.string.ctrl_live),
                        active = isLiveMode,
                        onClick = {
                            isLiveMode = true
                            playbackSpeed = 1
                            activePlaybackTimeMs = 0L
                            videoDecoder.resetStream()
                            streamClient.startLive(if (isHd) YiIoCtrl.RESOLUTION_HD else YiIoCtrl.RESOLUTION_SD)
                        }
                    )

                    ControlPill(
                        label = if (isHd) "HD" else "SD",
                        active = isHd,
                        onClick = {
                            isHd = !isHd
                            val res = if (isHd) YiIoCtrl.RESOLUTION_HD else YiIoCtrl.RESOLUTION_SD
                            videoDecoder.resetStream()
                            streamClient.setResolution(res)
                        }
                    )

                    ControlIconPill(
                        icon = if (isAudioOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        label = stringResource(if (isAudioOn) R.string.ctrl_audio_on else R.string.ctrl_audio_off),
                        active = isAudioOn,
                        onClick = {
                            isAudioOn = !isAudioOn
                            streamClient.setAudioEnabled(isAudioOn)
                        }
                    )

                    ControlIconPill(
                        icon = if (isTalking) Icons.Filled.Mic else Icons.Filled.MicOff,
                        label = stringResource(if (isTalking) R.string.ctrl_mic_on else R.string.ctrl_mic_off),
                        active = isTalking,
                        onClick = { toggleTalkback() }
                    )

                    ControlIconPill(
                        icon = if (isRecordingMp4) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                        label = stringResource(if (isRecordingMp4) R.string.ctrl_rec_stop else R.string.ctrl_rec_start),
                        active = isRecordingMp4,
                        dangerActive = true,
                        onClick = { toggleMp4Recording() }
                    )

                    ControlIconPill(
                        icon = Icons.Filled.CameraAlt,
                        label = stringResource(R.string.ctrl_snapshot),
                        active = false,
                        onClick = {
                            val bmp = textureViewRef.value?.bitmap
                            if (bmp == null) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(context.getString(R.string.player_no_active_frame))
                                }
                            } else {
                                scope.launch {
                                    val result = withContext(Dispatchers.IO) {
                                        SnapshotSaver.saveToGallery(context, bmp, device.name)
                                    }
                                    bmp.recycle()
                                    val msg = result.fold(
                                        onSuccess = { context.getString(R.string.player_snapshot_saved, it) },
                                        onFailure = { context.getString(R.string.player_snapshot_error, it.message.orEmpty()) }
                                    )
                                    snackbarHostState.showSnackbar(msg)
                                }
                            }
                        }
                    )

                    ControlIconPill(
                        icon = Icons.Filled.ControlCamera,
                        label = stringResource(R.string.ctrl_ptz),
                        active = showPtzPanel,
                        onClick = { showPtzPanel = !showPtzPanel }
                    )
                }

                // Lower area: optional PTZ Panel + microSD Archive
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (showPtzPanel) {
                        PtzControlPanel(
                            presets = ptzPresets,
                            motionTracking = motionTracking,
                            onMoveStart = { dir -> streamClient.ptzMove(dir) },
                            onMoveStop = { streamClient.ptzStop() },
                            onHome = { streamClient.ptzHome() },
                            onAddPreset = { streamClient.ptzAddPreset() },
                            onCallPreset = { idx -> streamClient.ptzCallPreset(idx) },
                            onDeletePreset = { idx -> streamClient.ptzDeletePreset(idx) },
                            onToggleMotionTracking = { enabled ->
                                motionTracking = enabled
                                streamClient.setMotionTracking(enabled)
                            }
                        )
                    }

                    // Archive / Alerts Tab Header + Speed Chips (when in SD mode)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ArchiveTabPill(
                                icon = Icons.Filled.SdStorage,
                                label = stringResource(R.string.sd_archive_title),
                                count = sdSegments.size,
                                selected = activeTab == ArchiveTab.SD_RECORDINGS,
                                onClick = { activeTab = ArchiveTab.SD_RECORDINGS }
                            )
                            ArchiveTabPill(
                                icon = Icons.Filled.NotificationsActive,
                                label = stringResource(R.string.alerts_tab_title),
                                count = mergedAlerts.size,
                                selected = activeTab == ArchiveTab.ALERTS,
                                onClick = {
                                    activeTab = ArchiveTab.ALERTS
                                    if (mergedAlerts.isEmpty() && !isLoadingAlerts) {
                                        refreshAlerts()
                                    }
                                }
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (!isLiveMode && activeTab == ArchiveTab.SD_RECORDINGS) {
                                listOf(1, 2, 4).forEach { spd ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (playbackSpeed == spd) YiColors.AccentDim else YiColors.Surface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (playbackSpeed == spd) YiColors.Accent else YiColors.Border
                                        ),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                playbackSpeed = spd
                                                streamClient.setPlaybackSpeed(spd)
                                            }
                                    ) {
                                        Text(
                                            text = "${spd}x",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (playbackSpeed == spd) YiColors.Accent else YiColors.TextSecondary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                            TextButton(
                                onClick = {
                                    if (activeTab == ArchiveTab.SD_RECORDINGS) {
                                        streamClient.requestSdAvailableDays(30)
                                        requestDaySdEvents(selectedDayOffset)
                                    } else {
                                        refreshAlerts()
                                    }
                                },
                                enabled = if (activeTab == ArchiveTab.SD_RECORDINGS) !isLoadingSd else !isLoadingAlerts
                            ) {
                                val busy = if (activeTab == ArchiveTab.SD_RECORDINGS) isLoadingSd else isLoadingAlerts
                                Text(
                                    text = if (busy) "…" else stringResource(R.string.action_refresh),
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    if (activeTab == ArchiveTab.ALERTS) {
                        val alertDateTimeFmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()) }
                        when {
                            isLoadingAlerts && mergedAlerts.isEmpty() -> {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = YiColors.Accent, modifier = Modifier.size(28.dp))
                                }
                            }
                            mergedAlerts.isEmpty() -> {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(
                                        text = stringResource(R.string.alerts_empty),
                                        color = YiColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            else -> {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(bottom = 12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(mergedAlerts, key = { it.id }) { alert ->
                                        val alertIcon = alertIconFor(alert.type)
                                        val alertTitle = alertLabelFor(context, alert.type)
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = YiColors.Surface,
                                            border = BorderStroke(1.dp, YiColors.Border),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    // Jump 5 seconds before event timestamp on microSD so the trigger is visible
                                                    seekToSdTime((alert.timestampMs - 5_000L).coerceAtLeast(0L))
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(34.dp)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(YiColors.AccentDim),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = alertIcon,
                                                        contentDescription = null,
                                                        tint = YiColors.Accent,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = alertTitle,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = YiColors.TextPrimary
                                                    )
                                                    Text(
                                                        text = buildString {
                                                            append(alertDateTimeFmt.format(Date(alert.timestampMs)))
                                                            if (alert.durationSec > 0) {
                                                                append(" · ")
                                                                append(formatDuration(context, alert.durationSec))
                                                            }
                                                            append(" · ")
                                                            append(
                                                                context.getString(
                                                                    if (alert.fromP2p) R.string.alerts_source_sd else R.string.alerts_source_cloud
                                                                )
                                                            )
                                                        },
                                                        fontSize = 11.sp,
                                                        color = YiColors.TextSecondary
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Filled.PlayArrow,
                                                    contentDescription = stringResource(R.string.alerts_jump_sd),
                                                    tint = YiColors.Accent
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // 30-day scrollable chips with recording-availability indicator dot
                        val todayLabel = stringResource(R.string.sd_day_today)
                        val yesterdayLabel = stringResource(R.string.sd_day_yesterday)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val dayFmt = remember { SimpleDateFormat("dd.MM", Locale.getDefault()) }
                            for (offset in 0..29) {
                                val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -offset) }
                                val key = dayKeyFmt.format(cal.time)
                                val hasRec = sdAvailableDayKeys.contains(key)
                                val label = when (offset) {
                                    0 -> todayLabel
                                    1 -> yesterdayLabel
                                    else -> dayFmt.format(cal.time)
                                }
                                val selected = selectedDayOffset == offset
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        selectedDayOffset = offset
                                        requestDaySdEvents(offset)
                                    },
                                    label = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            if (hasRec) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(YiColors.Online)
                                                )
                                            }
                                            Text(label, fontSize = 12.sp)
                                        }
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = YiColors.Surface,
                                        labelColor = if (hasRec) YiColors.TextPrimary else YiColors.TextSecondary,
                                        selectedContainerColor = YiColors.AccentDim,
                                        selectedLabelColor = YiColors.Accent
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = YiColors.Border,
                                        selectedBorderColor = YiColors.Accent
                                    )
                                )
                            }
                        }

                        // Interactive 24h scrubber timeline bar
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            InteractiveSdTimelineBar(
                                dayOffset = selectedDayOffset,
                                segments = sdSegments,
                                cursorTimeMs = scrubPreviewTimeMs ?: if (!isLiveMode) activePlaybackTimeMs else null,
                                onScrubPreview = { scrubPreviewTimeMs = it },
                                onSeekCommit = { targetMs ->
                                    scrubPreviewTimeMs = null
                                    seekToSdTime(targetMs)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(26.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("00:00", fontSize = 10.sp, color = YiColors.TextSecondary)
                                Text(
                                    text = scrubPreviewTimeMs?.let {
                                        stringResource(R.string.sd_seek_preview_fmt, timeFmt.format(Date(it)))
                                    } ?: stringResource(R.string.sd_seek_hint),
                                    fontSize = 10.sp,
                                    color = if (scrubPreviewTimeMs != null) YiColors.Accent else YiColors.TextSecondary
                                )
                                Text("24:00", fontSize = 10.sp, color = YiColors.TextSecondary)
                            }
                        }

                        when {
                            isLoadingSd -> {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = YiColors.Accent, modifier = Modifier.size(28.dp))
                                }
                            }

                            sdSegments.isEmpty() -> {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(R.string.sd_empty_day),
                                        color = YiColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }

                            else -> {
                                LazyColumn(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(bottom = 12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    items(sdSegments) { seg ->
                                        val startStr = timeFmt.format(Date(seg.startTimeMs))
                                        val endStr = timeFmt.format(Date(seg.endTimeMs))
                                        val durText = formatDuration(context, seg.durationSec)
                                        val isPlayingThis = !isLiveMode &&
                                            activePlaybackTimeMs >= seg.startTimeMs &&
                                            activePlaybackTimeMs <= seg.endTimeMs + 5000L
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isPlayingThis) YiColors.AccentDim.copy(alpha = 0.55f) else YiColors.Surface,
                                            border = BorderStroke(
                                                1.dp,
                                                if (isPlayingThis) YiColors.Accent else YiColors.Border
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { seekToSdTime(seg.startTimeMs) }
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column {
                                                    Text(
                                                        text = "$startStr – $endStr",
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = YiColors.TextPrimary
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.sd_duration_fmt, durText),
                                                        fontSize = 12.sp,
                                                        color = YiColors.TextSecondary
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Filled.PlayArrow,
                                                    contentDescription = stringResource(R.string.sd_play),
                                                    tint = YiColors.Accent
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        CameraSettingsDialog(
            device = device,
            deviceInfo = deviceInfo,
            onDismiss = { showSettings = false },
            onRefreshInfo = { streamClient.requestDeviceInfo() },
            onSetCameraEnabled = { enabled -> streamClient.setCameraEnabled(enabled) },
            onSetLedEnabled = { enabled -> streamClient.setLedEnabled(enabled) },
            onSetImageFlip = { flipped -> streamClient.setImageFlip(flipped) },
            onSetLdcEnabled = { enabled -> streamClient.setLdcEnabled(enabled) },
            onSetMicEnabled = { enabled -> streamClient.setMicEnabled(enabled) },
            onSetDayNightMode = { mode -> streamClient.setDayNightMode(mode) },
            onSetSpeakerVolume = { vol -> streamClient.setSpeakerVolume(vol) },
            onSetRecordMode = { mode -> streamClient.setRecordMode(mode) },
            onSafeEjectSd = { streamClient.safeEjectSdCard() },
            onFormatSd = { streamClient.formatSdCard() },
            onSetMotionDetection = { enabled -> streamClient.setMotionDetectionEnabled(enabled) },
            onSetAlarmSensitivity = { lvl -> streamClient.setAlarmSensitivity(lvl) },
            onSetHumanDetection = { enabled -> streamClient.setHumanDetectionEnabled(enabled) },
            onSetBabyCrying = { enabled -> streamClient.setBabyCryingEnabled(enabled) },
            onSetAbnormalSound = { enabled -> streamClient.setAbnormalSoundEnabled(enabled) },
            onSetAlarmRing = { enabled -> streamClient.setAlarmRingEnabled(enabled) },
            onRename = onRenameDevice,
            onManagePin = onManagePin,
            onSwitchWifi = {
                if (deviceInfo?.wifiSwitchSupported == true) {
                    streamClient.setWifiSwitchMode(YiIoCtrl.WIFI_SWITCH_START)
                }
                onSwitchWifi()
            },
            onShare = onShareDevice,
            onReboot = { streamClient.rebootCamera() },
            onUnbind = onUnbindDevice
        )
    }

    if (showDiagnostics) {
        AlertDialog(
            onDismissRequest = { showDiagnostics = false },
            containerColor = YiColors.SurfaceElevated,
            title = { Text(stringResource(R.string.diag_title), color = YiColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = buildString {
                            appendLine("UID: ${device.uid}")
                            appendLine("P2PID: ${device.p2pId}")
                            appendLine(context.getString(R.string.diag_transport_fmt, diagnostics.transport, diagnostics.mode.ifBlank { "…" }))
                            appendLine(context.getString(R.string.diag_remote_fmt, diagnostics.remoteIp.ifBlank { "-" }))
                            appendLine(context.getString(R.string.diag_encryption_fmt, device.isMediaEncrypted.toString()))
                            appendLine(context.getString(R.string.diag_clock_fmt, if (deviceInfo?.isUtc ?: device.isRegionUtcDefault) "UTC" else "GMT+8"))
                            appendLine(context.getString(R.string.diag_sd_fmt, deviceInfo?.formatTfStatus(context) ?: "-"))
                            appendLine(
                                context.getString(
                                    R.string.diag_video_fmt,
                                    videoStats.width,
                                    videoStats.height,
                                    videoStats.codecLabel,
                                    videoStats.fps,
                                    videoStats.kbps
                                )
                            )
                        },
                        fontSize = 12.sp,
                        color = YiColors.TextPrimary
                    )
                    Surface(
                        color = YiColors.Background,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                    ) {
                        LazyColumn(
                            contentPadding = PaddingValues(8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            items(logs.reversed()) { line ->
                                Text(
                                    text = line,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = YiColors.TextSecondary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDiagnostics = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDiagnostics = false
                    reconnect(forceRelay = true)
                }) {
                    Text(stringResource(R.string.player_force_relay))
                }
            }
        )
    }
}

@Composable
private fun ControlPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) YiColors.AccentDim else YiColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (active) YiColors.Accent else YiColors.Border),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) YiColors.Accent else YiColors.TextPrimary,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun ControlIconPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    dangerActive: Boolean = false,
    onClick: () -> Unit
) {
    val activeBg = if (dangerActive) YiColors.Danger.copy(alpha = 0.25f) else YiColors.AccentDim
    val activeFg = if (dangerActive) YiColors.Danger else YiColors.Accent
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) activeBg else YiColors.SurfaceElevated,
        border = BorderStroke(1.dp, if (active) activeFg else YiColors.Border),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeFg else YiColors.TextPrimary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (active) activeFg else YiColors.TextPrimary
            )
        }
    }
}

@Composable
private fun InteractiveSdTimelineBar(
    dayOffset: Int,
    segments: List<SdRecordSegment>,
    cursorTimeMs: Long?,
    onScrubPreview: (Long?) -> Unit,
    onSeekCommit: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val dayStartMs = remember(dayOffset) {
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -dayOffset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val dayDurationMs = 24L * 3600L * 1000L
    var dragMs by remember(dayOffset) { mutableStateOf<Long?>(null) }

    fun xToTargetMs(x: Float, width: Float): Long {
        if (width <= 0f) return dayStartMs
        val frac = (x / width).coerceIn(0f, 1f)
        val rawMs = dayStartMs + (frac * dayDurationMs).toLong()
        if (segments.isEmpty()) return rawMs
        val containing = segments.firstOrNull { rawMs in it.startTimeMs..it.endTimeMs }
        if (containing != null) return rawMs
        val nearest = segments.minByOrNull { seg ->
            minOf(kotlin.math.abs(rawMs - seg.startTimeMs), kotlin.math.abs(rawMs - seg.endTimeMs))
        } ?: return rawMs
        val dist = minOf(kotlin.math.abs(rawMs - nearest.startTimeMs), kotlin.math.abs(rawMs - nearest.endTimeMs))
        return if (dist <= 15 * 60_000L) nearest.startTimeMs else rawMs
    }

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(YiColors.SurfaceElevated)
            .pointerInput(dayStartMs, segments) {
                detectTapGestures { offset ->
                    val target = xToTargetMs(offset.x, size.width.toFloat())
                    onSeekCommit(target)
                }
            }
            .pointerInput(dayStartMs, segments) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val t = xToTargetMs(offset.x, size.width.toFloat())
                        dragMs = t
                        onScrubPreview(t)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val t = xToTargetMs(change.position.x, size.width.toFloat())
                        dragMs = t
                        onScrubPreview(t)
                    },
                    onDragCancel = {
                        dragMs = null
                        onScrubPreview(null)
                    },
                    onDragEnd = {
                        val commit = dragMs
                        dragMs = null
                        if (commit != null) {
                            onSeekCommit(commit)
                        } else {
                            onScrubPreview(null)
                        }
                    }
                )
            }
    ) {
        val w = size.width
        val h = size.height

        for (hour in listOf(6, 12, 18)) {
            val x = (hour / 24f) * w
            drawLine(
                color = YiColors.Border,
                start = Offset(x, 0f),
                end = Offset(x, h),
                strokeWidth = 1.5f
            )
        }

        segments.forEach { seg ->
            val startFrac = ((seg.startTimeMs - dayStartMs).toFloat() / dayDurationMs).coerceIn(0f, 1f)
            val endFrac = ((seg.endTimeMs - dayStartMs).toFloat() / dayDurationMs).coerceIn(startFrac, 1f)
            val segW = ((endFrac - startFrac) * w).coerceAtLeast(3f)
            drawRect(
                color = YiColors.Accent,
                topLeft = Offset(startFrac * w, 3f),
                size = Size(segW, h - 6f)
            )
        }

        if (cursorTimeMs != null && cursorTimeMs in dayStartMs..(dayStartMs + dayDurationMs)) {
            val frac = ((cursorTimeMs - dayStartMs).toFloat() / dayDurationMs).coerceIn(0f, 1f)
            val cx = frac * w
            drawLine(
                color = Color.White,
                start = Offset(cx, 0f),
                end = Offset(cx, h),
                strokeWidth = 4f
            )
        }
    }
}

private fun formatDuration(context: Context, sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return when {
        h > 0 -> context.getString(R.string.dur_hours_mins_fmt, h, m)
        m > 0 -> context.getString(R.string.dur_mins_secs_fmt, m, s)
        else -> context.getString(R.string.dur_secs_fmt, s)
    }
}

private fun formatRecClock(totalSec: Int): String {
    val m = totalSec / 60
    val s = totalSec % 60
    return "%02d:%02d".format(m, s)
}

private fun setImmersiveMode(activity: Activity, immersive: Boolean) {
    val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
    if (immersive) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
private fun ArchiveTabPill(
    icon: ImageVector,
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) YiColors.AccentDim else YiColors.Surface,
        border = BorderStroke(1.dp, if (selected) YiColors.Accent else YiColors.Border),
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) YiColors.Accent else YiColors.TextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) YiColors.Accent else YiColors.TextPrimary
            )
            if (count > 0) {
                Text(
                    text = "$count",
                    fontSize = 11.sp,
                    color = if (selected) YiColors.Accent else YiColors.TextSecondary
                )
            }
        }
    }
}

private fun mergeAlertEvents(
    cloud: List<CameraAlertEvent>,
    p2p: List<CameraAlertEvent>
): List<CameraAlertEvent> {
    if (cloud.isEmpty()) return p2p.sortedByDescending { it.timestampMs }
    if (p2p.isEmpty()) return cloud.sortedByDescending { it.timestampMs }
    val combined = ArrayList<CameraAlertEvent>(cloud.size + p2p.size)
    combined.addAll(cloud)
    for (ev in p2p) {
        val dup = cloud.any { kotlin.math.abs(it.timestampMs - ev.timestampMs) <= 5_000L }
        if (!dup) combined.add(ev)
    }
    return combined.sortedByDescending { it.timestampMs }
}

private fun alertIconFor(type: CameraAlertType): ImageVector = when (type) {
    CameraAlertType.HUMAN -> Icons.Filled.Person
    CameraAlertType.BABY_CRYING -> Icons.Filled.ChildCare
    CameraAlertType.ABNORMAL_SOUND -> Icons.Filled.GraphicEq
    CameraAlertType.VEHICLE -> Icons.Filled.DirectionsCar
    CameraAlertType.PET -> Icons.Filled.Pets
    CameraAlertType.FACE -> Icons.Filled.Face
    CameraAlertType.MOTION, CameraAlertType.OTHER -> Icons.AutoMirrored.Filled.DirectionsRun
}

private fun alertLabelFor(context: Context, type: CameraAlertType): String = when (type) {
    CameraAlertType.HUMAN -> context.getString(R.string.alert_type_human)
    CameraAlertType.BABY_CRYING -> context.getString(R.string.alert_type_baby_crying)
    CameraAlertType.ABNORMAL_SOUND -> context.getString(R.string.alert_type_sound)
    CameraAlertType.VEHICLE -> context.getString(R.string.alert_type_vehicle)
    CameraAlertType.PET -> context.getString(R.string.alert_type_pet)
    CameraAlertType.FACE -> context.getString(R.string.alert_type_face)
    CameraAlertType.MOTION -> context.getString(R.string.alert_type_motion)
    CameraAlertType.OTHER -> context.getString(R.string.alert_type_other)
}
