package com.bonux.yihome.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bonux.yihome.R
import com.bonux.yihome.cloud.BindCheckResult
import com.bonux.yihome.cloud.BindCheckState
import com.bonux.yihome.cloud.QrCodeGenerator
import com.bonux.yihome.cloud.RawWifiAp
import com.bonux.yihome.cloud.WifiNetworkItem
import com.bonux.yihome.cloud.WifiScanAggregator
import com.bonux.yihome.cloud.YiCloudException
import com.bonux.yihome.cloud.YiCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class PairingStep {
    WIFI_INPUT,
    SHOW_QR,
    NAME_CAMERA
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddCameraScreen(
    target: PairingTarget,
    onRequestBindKey: suspend () -> Result<String>,
    onPollBindKey: suspend (String) -> Result<BindCheckResult>,
    onFinishRename: suspend (uid: String, name: String) -> Result<Unit>,
    onClose: (refreshAfter: Boolean) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val isSwitchWifi = target is PairingTarget.SwitchWifi
    val switchDevice = (target as? PairingTarget.SwitchWifi)?.device

    var step by remember { mutableStateOf(PairingStep.WIFI_INPUT) }
    var ssid by rememberSaveable {
        mutableStateOf(
            switchDevice?.ssid?.takeIf { it.isNotBlank() }
                ?: readConnectedWifiSsid(context).orEmpty()
        )
    }
    var wifiPassword by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var wifiHintError by remember { mutableStateOf<String?>(null) }

    // Nearby Wi-Fi scanner state
    var hasLocationPermission by remember { mutableStateOf(hasWifiScanPermission(context)) }
    var isLocationEnabled by remember { mutableStateOf(isSystemLocationEnabled(context)) }
    var isScanningWifi by remember { mutableStateOf(false) }
    var wifiNetworks by remember { mutableStateOf<List<WifiNetworkItem>>(emptyList()) }
    var selectedNetworkIs5GhzOnly by remember { mutableStateOf(false) }

    fun refreshCachedScanResults() {
        if (!hasWifiScanPermission(context)) return
        isLocationEnabled = isSystemLocationEnabled(context)
        val currentSsid = readConnectedWifiSsid(context)
        val list = readScannedWifiNetworks(context, currentSsid)
        wifiNetworks = list
        if (ssid.isBlank() && !currentSsid.isNullOrBlank()) {
            ssid = currentSsid
            selectedNetworkIs5GhzOnly = list.firstOrNull { it.ssid == currentSsid }?.is5GhzOnly == true
        }
    }

    @Suppress("DEPRECATION")
    fun triggerWifiScan() {
        if (!hasWifiScanPermission(context)) return
        isLocationEnabled = isSystemLocationEnabled(context)
        refreshCachedScanResults()
        if (!isLocationEnabled) {
            isScanningWifi = false
            return
        }
        isScanningWifi = true
        runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.startScan()
        }
        scope.launch {
            delay(4500L)
            refreshCachedScanResults()
            isScanningWifi = false
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
        hasLocationPermission = granted
        if (granted) {
            triggerWifiScan()
        }
    }

    // Re-check location toggle & scan when returning from Android Location Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && step == PairingStep.WIFI_INPUT) {
                hasLocationPermission = hasWifiScanPermission(context)
                isLocationEnabled = isSystemLocationEnabled(context)
                if (hasLocationPermission) {
                    triggerWifiScan()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Listen for live Wi-Fi scan completion broadcasts
    DisposableEffect(step, hasLocationPermission) {
        if (step != PairingStep.WIFI_INPUT || !hasLocationPermission) {
            return@DisposableEffect onDispose {}
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                refreshCachedScanResults()
                isScanningWifi = false
            }
        }
        val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }
        triggerWifiScan()
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    // QR & binding state
    var bindKey by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isGeneratingQr by remember { mutableStateOf(false) }
    var qrError by remember { mutableStateOf<String?>(null) }
    var pollStatusText by remember { mutableStateOf<String?>(null) }
    var showFullscreenQr by remember { mutableStateOf(false) }
    var qrReloadToken by remember { mutableIntStateOf(0) }

    // Step 3 (naming)
    var boundUid by remember { mutableStateOf("") }
    var cameraName by rememberSaveable { mutableStateOf("") }
    var isSavingName by remember { mutableStateOf(false) }

    // Maximize screen brightness while showing QR code so camera lens scans effortlessly
    DisposableEffect(step) {
        val window = activity?.window
        val prevBrightness = window?.attributes?.screenBrightness ?: -1f
        if (step == PairingStep.SHOW_QR && window != null) {
            val lp = window.attributes
            lp.screenBrightness = 1.0f
            window.attributes = lp
        }
        onDispose {
            if (window != null) {
                val lp = window.attributes
                lp.screenBrightness = prevBrightness
                window.attributes = lp
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            qrBitmap?.recycle()
            qrBitmap = null
        }
    }

    BackHandler {
        when {
            showFullscreenQr -> showFullscreenQr = false
            step == PairingStep.SHOW_QR -> step = PairingStep.WIFI_INPUT
            step == PairingStep.NAME_CAMERA -> onClose(true)
            else -> onClose(false)
        }
    }

    // Generate QR when entering SHOW_QR or refreshing
    LaunchedEffect(step, qrReloadToken) {
        if (step != PairingStep.SHOW_QR) return@LaunchedEffect
        isGeneratingQr = true
        qrError = null
        pollStatusText = null
        bindKey = null

        val payload = if (isSwitchWifi && switchDevice != null) {
            val showDid = switchDevice.showDid.ifBlank { switchDevice.uid }
            YiCrypto.buildSwitchWifiQrPayload(showDid, ssid.trim(), wifiPassword)
        } else {
            val res = onRequestBindKey()
            val key = res.getOrNull()
            if (key.isNullOrBlank()) {
                val err = res.exceptionOrNull()
                qrError = when (err) {
                    is YiCloudException -> err.messageResId?.let { context.getString(it, *err.messageArgs.toTypedArray()) } ?: err.message
                    else -> err?.message ?: context.getString(R.string.pairing_qr_error)
                }
                isGeneratingQr = false
                return@LaunchedEffect
            }
            bindKey = key
            YiCrypto.buildPairingQrPayload(key, ssid.trim(), wifiPassword)
        }

        val bmp = withContext(Dispatchers.Default) { QrCodeGenerator.generateBitmap(payload, 760) }
        qrBitmap?.recycle()
        qrBitmap = bmp
        if (bmp == null) {
            qrError = context.getString(R.string.pairing_qr_error)
        }
        isGeneratingQr = false
    }

    // Poll check_bindkey automatically in NewCamera mode
    LaunchedEffect(step, bindKey) {
        val key = bindKey
        if (step != PairingStep.SHOW_QR || isSwitchWifi || key.isNullOrBlank()) return@LaunchedEffect

        val startedAt = System.currentTimeMillis()
        pollStatusText = context.getString(R.string.pairing_waiting_scan)
        while (isActive && step == PairingStep.SHOW_QR && bindKey == key) {
            if (System.currentTimeMillis() - startedAt > 240_000L) {
                qrError = context.getString(R.string.pairing_status_expired)
                break
            }
            val result = onPollBindKey(key)
            val data = result.getOrNull()
            if (data != null) {
                when (data.state) {
                    BindCheckState.SUCCESS -> {
                        boundUid = data.uid
                        step = PairingStep.NAME_CAMERA
                        return@LaunchedEffect
                    }
                    BindCheckState.WAITING -> {
                        pollStatusText = context.getString(R.string.pairing_waiting_scan)
                        delay(data.checkAfterSec.coerceIn(2, 10) * 1000L)
                    }
                    BindCheckState.ALREADY_BOUND_OR_WRONG_REGION -> {
                        qrError = context.getString(R.string.pairing_status_already_bound)
                        return@LaunchedEffect
                    }
                    BindCheckState.EXPIRED -> {
                        qrError = context.getString(R.string.pairing_status_expired)
                        return@LaunchedEffect
                    }
                    BindCheckState.NOT_FOUND -> {
                        qrError = context.getString(R.string.pairing_status_not_found)
                        return@LaunchedEffect
                    }
                    BindCheckState.SERVER_ERROR -> {
                        qrError = context.getString(R.string.pairing_status_server_error, data.ret)
                        return@LaunchedEffect
                    }
                }
            } else {
                delay(3000L)
            }
        }
    }

    Scaffold(
        containerColor = YiColors.Background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(
                            if (isSwitchWifi) R.string.pairing_switch_wifi_title else R.string.pairing_add_title
                        ),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YiColors.TextPrimary
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (step == PairingStep.SHOW_QR) {
                                step = PairingStep.WIFI_INPUT
                            } else {
                                onClose(step == PairingStep.NAME_CAMERA)
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                            tint = YiColors.TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = YiColors.Background)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            when (step) {
                PairingStep.WIFI_INPUT -> {
                    // Instructions card
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = YiColors.Surface,
                        border = BorderStroke(1.dp, YiColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Wifi,
                                    contentDescription = null,
                                    tint = YiColors.Accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = stringResource(R.string.pairing_prep_title),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = YiColors.TextPrimary
                                )
                            }
                            Text(
                                text = stringResource(
                                    if (isSwitchWifi) R.string.pairing_prep_switch_body else R.string.pairing_prep_new_body
                                ),
                                fontSize = 12.sp,
                                color = YiColors.TextSecondary,
                                lineHeight = 17.sp
                            )
                        }
                    }

                    // Selectable Nearby Wi-Fi Networks Picker
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = YiColors.Surface,
                        border = BorderStroke(1.dp, YiColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.pairing_wifi_list_title),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = YiColors.TextPrimary
                                )
                                if (hasLocationPermission) {
                                    TextButton(
                                        onClick = { triggerWifiScan() },
                                        enabled = !isScanningWifi
                                    ) {
                                        if (isScanningWifi) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp,
                                                color = YiColors.Accent
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(R.string.pairing_wifi_scanning), fontSize = 12.sp)
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.Refresh,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.action_refresh), fontSize = 12.sp)
                                        }
                                    }
                                }
                            }

                            when {
                                !hasLocationPermission -> {
                                    Text(
                                        text = stringResource(R.string.pairing_wifi_permission_explain),
                                        fontSize = 12.sp,
                                        color = YiColors.TextSecondary
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            locationPermissionLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                                )
                                            )
                                        },
                                        border = BorderStroke(1.dp, YiColors.Accent),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.Accent),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Filled.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.pairing_wifi_scan_btn), fontSize = 13.sp)
                                    }
                                }

                                !isLocationEnabled -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.LocationOff,
                                            contentDescription = null,
                                            tint = YiColors.Warning,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.pairing_wifi_location_off),
                                            fontSize = 12.sp,
                                            color = YiColors.Warning,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                            }
                                        },
                                        border = BorderStroke(1.dp, YiColors.Warning),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.Warning),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(stringResource(R.string.pairing_wifi_open_location), fontSize = 12.sp)
                                    }
                                }

                                wifiNetworks.isEmpty() -> {
                                    Text(
                                        text = stringResource(
                                            if (isScanningWifi) R.string.pairing_wifi_scanning else R.string.pairing_wifi_list_empty
                                        ),
                                        fontSize = 12.sp,
                                        color = YiColors.TextSecondary
                                    )
                                }

                                else -> {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 220.dp)
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        wifiNetworks.forEachIndexed { idx, net ->
                                            val isSelected = ssid.trim() == net.ssid
                                            WifiNetworkRow(
                                                item = net,
                                                selected = isSelected,
                                                onClick = {
                                                    ssid = net.ssid
                                                    selectedNetworkIs5GhzOnly = net.is5GhzOnly
                                                    wifiHintError = null
                                                    if (!net.isSecured) {
                                                        wifiPassword = ""
                                                    }
                                                }
                                            )
                                            if (idx < wifiNetworks.lastIndex) {
                                                HorizontalDivider(color = YiColors.Border.copy(alpha = 0.6f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Manual SSID field (always editable for hidden networks or custom input)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = ssid,
                            onValueChange = {
                                ssid = it
                                selectedNetworkIs5GhzOnly =
                                    wifiNetworks.firstOrNull { n -> n.ssid == it.trim() }?.is5GhzOnly == true
                                wifiHintError = null
                            },
                            label = { Text(stringResource(R.string.pairing_wifi_ssid_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = stringResource(
                                if (selectedNetworkIs5GhzOnly) R.string.pairing_wifi_5ghz_warning else R.string.pairing_wifi_24ghz_note
                            ),
                            fontSize = 11.sp,
                            color = if (selectedNetworkIs5GhzOnly) YiColors.Danger else YiColors.Warning
                        )
                    }

                    // Password field
                    OutlinedTextField(
                        value = wifiPassword,
                        onValueChange = { wifiPassword = it },
                        label = { Text(stringResource(R.string.pairing_wifi_password_label)) },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = stringResource(R.string.login_show_password),
                                    tint = YiColors.TextSecondary
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (!wifiHintError.isNullOrBlank()) {
                        Text(
                            text = wifiHintError!!,
                            color = YiColors.Danger,
                            fontSize = 12.sp
                        )
                    }

                    Spacer(Modifier.height(4.dp))

                    Button(
                        onClick = {
                            if (ssid.trim().isBlank()) {
                                wifiHintError = context.getString(R.string.pairing_wifi_ssid_required)
                            } else {
                                wifiHintError = null
                                step = PairingStep.SHOW_QR
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.QrCode2,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.pairing_generate_qr),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                PairingStep.SHOW_QR -> {
                    Text(
                        text = stringResource(R.string.pairing_scan_instruction),
                        fontSize = 13.sp,
                        color = YiColors.TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // White high-contrast QR card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, YiColors.Border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(enabled = qrBitmap != null) { showFullscreenQr = true }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                isGeneratingQr -> {
                                    CircularProgressIndicator(color = YiColors.Accent)
                                }
                                qrBitmap != null -> {
                                    Image(
                                        bitmap = qrBitmap!!.asImageBitmap(),
                                        contentDescription = "QR",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                else -> {
                                    Text(
                                        text = qrError ?: stringResource(R.string.pairing_qr_error),
                                        color = YiColors.Danger,
                                        textAlign = TextAlign.Center,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }

                    if (qrBitmap != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ZoomIn,
                                contentDescription = null,
                                tint = YiColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.pairing_tap_enlarge),
                                fontSize = 12.sp,
                                color = YiColors.TextSecondary
                            )
                        }
                    }

                    // Live status or error panel
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (qrError != null) YiColors.Danger.copy(alpha = 0.14f) else YiColors.Surface,
                        border = BorderStroke(1.dp, if (qrError != null) YiColors.Danger else YiColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (qrError == null && !isSwitchWifi) {
                                CircularProgressIndicator(
                                    color = YiColors.Accent,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = qrError ?: if (isSwitchWifi) {
                                    stringResource(R.string.pairing_switch_wifi_waiting)
                                } else {
                                    pollStatusText ?: stringResource(R.string.pairing_waiting_scan)
                                },
                                fontSize = 13.sp,
                                color = if (qrError != null) YiColors.Danger else YiColors.TextPrimary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { qrReloadToken++ },
                            enabled = !isGeneratingQr,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.pairing_refresh_qr))
                        }
                        if (isSwitchWifi) {
                            Button(
                                onClick = { onClose(true) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.action_done))
                            }
                        } else {
                            OutlinedButton(
                                onClick = { step = PairingStep.WIFI_INPUT },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(stringResource(R.string.pairing_edit_wifi))
                            }
                        }
                    }
                }

                PairingStep.NAME_CAMERA -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(YiColors.Online.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = YiColors.Online,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.pairing_success_title),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = YiColors.TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.pairing_success_subtitle),
                            fontSize = 13.sp,
                            color = YiColors.TextSecondary,
                            textAlign = TextAlign.Center
                        )
                    }

                    OutlinedTextField(
                        value = cameraName,
                        onValueChange = { cameraName = it },
                        label = { Text(stringResource(R.string.manage_rename_label)) },
                        singleLine = true,
                        enabled = !isSavingName,
                        modifier = Modifier.fillMaxWidth()
                    )

                    val presets = listOf(
                        stringResource(R.string.room_living),
                        stringResource(R.string.room_kitchen),
                        stringResource(R.string.room_bedroom),
                        stringResource(R.string.room_entrance),
                        stringResource(R.string.room_kids),
                        stringResource(R.string.room_balcony),
                        stringResource(R.string.room_office)
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { preset ->
                            val selected = cameraName == preset
                            FilterChip(
                                selected = selected,
                                onClick = { cameraName = preset },
                                label = { Text(preset, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = YiColors.Surface,
                                    labelColor = YiColors.TextSecondary,
                                    selectedContainerColor = YiColors.AccentDim,
                                    selectedLabelColor = YiColors.Accent
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Button(
                        onClick = {
                            isSavingName = true
                            scope.launch {
                                onFinishRename(boundUid, cameraName)
                                isSavingName = false
                            }
                        },
                        enabled = !isSavingName,
                        colors = ButtonDefaults.buttonColors(containerColor = YiColors.Accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isSavingName) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(
                                text = stringResource(R.string.pairing_finish_btn),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFullscreenQr && qrBitmap != null) {
        Dialog(
            onDismissRequest = { showFullscreenQr = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White)
                    .clickable { showFullscreenQr = false }
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = qrBitmap!!.asImageBitmap(),
                    contentDescription = "QR Fullscreen",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                )
            }
        }
    }
}

@Composable
private fun WifiNetworkRow(
    item: WifiNetworkItem,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) YiColors.AccentDim.copy(alpha = 0.45f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Wifi,
            contentDescription = null,
            tint = when {
                selected -> YiColors.Accent
                item.is5GhzOnly -> YiColors.Warning
                else -> YiColors.TextPrimary
            },
            modifier = Modifier.size(18.dp)
        )

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.ssid,
                    fontSize = 13.sp,
                    fontWeight = if (selected || item.isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) YiColors.Accent else YiColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.isCurrent) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = YiColors.Online.copy(alpha = 0.2f)
                    ) {
                        Text(
                            text = stringResource(R.string.pairing_wifi_connected_badge),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = YiColors.Online,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }

        // Band badge (2.4 GHz vs 5 GHz only)
        Surface(
            shape = RoundedCornerShape(4.dp),
            color = if (item.is5GhzOnly) YiColors.Warning.copy(alpha = 0.2f) else YiColors.SurfaceElevated
        ) {
            Text(
                text = when {
                    item.has24Ghz && item.has5Ghz -> "2.4 / 5G"
                    item.is5GhzOnly -> "5 GHz"
                    else -> "2.4 GHz"
                },
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = if (item.is5GhzOnly) YiColors.Warning else YiColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }

        if (item.isSecured) {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = YiColors.TextSecondary,
                modifier = Modifier.size(13.dp)
            )
        }

        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = YiColors.Accent,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private fun hasWifiScanPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

private fun isSystemLocationEnabled(context: Context): Boolean {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
    return LocationManagerCompat.isLocationEnabled(lm)
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private fun readScannedWifiNetworks(context: Context, currentSsid: String?): List<WifiNetworkItem> {
    if (!hasWifiScanPermission(context)) return emptyList()
    return runCatching {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return emptyList()
        val raw = wm.scanResults.orEmpty().mapNotNull { sr ->
            val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sr.wifiSsid?.bytes?.let { String(it, Charsets.UTF_8) }
                    ?.ifBlank { sr.wifiSsid?.toString()?.removePrefix("\"")?.removeSuffix("\"") }
                    .orEmpty()
            } else {
                sr.SSID.orEmpty()
            }
            if (name.isBlank()) null else RawWifiAp(
                ssid = name,
                frequencyMhz = sr.frequency,
                rssiDbm = sr.level,
                capabilities = sr.capabilities.orEmpty()
            )
        }
        WifiScanAggregator.aggregate(raw, currentSsid)
    }.getOrDefault(emptyList())
}

@Suppress("DEPRECATION")
private fun readConnectedWifiSsid(context: Context): String? {
    return runCatching {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return null
        val raw = wm.connectionInfo?.ssid ?: return null
        val cleaned = raw.removePrefix("\"").removeSuffix("\"")
        if (cleaned.isBlank() || cleaned.equals("<unknown ssid>", ignoreCase = true)) null else cleaned
    }.getOrNull()
}
