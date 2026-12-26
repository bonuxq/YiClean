package com.bonux.yihome.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bonux.yihome.R
import com.bonux.yihome.cloud.YiDevice
import com.bonux.yihome.cloud.YiSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraListScreen(
    session: YiSession,
    devices: List<YiDevice>,
    isLoading: Boolean,
    errorMessage: String?,
    pinPromptDevice: YiDevice?,
    pinError: String?,
    isVerifyingPin: Boolean,
    onRefresh: () -> Unit,
    onOpenLanguage: () -> Unit,
    onOpenDevice: (YiDevice) -> Unit,
    onDismissPin: () -> Unit,
    onSubmitPin: (String) -> Unit,
    onLogout: () -> Unit
) {
    val regionLabel = stringResource(session.region.displayNameRes)

    Scaffold(
        containerColor = YiColors.Background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.cameras_title),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = YiColors.TextPrimary
                        )
                        Text(
                            text = "${session.email} · $regionLabel",
                            fontSize = 12.sp,
                            color = YiColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !isLoading) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.action_refresh),
                            tint = YiColors.TextPrimary
                        )
                    }
                    IconButton(onClick = onOpenLanguage) {
                        Icon(
                            imageVector = Icons.Filled.Language,
                            contentDescription = stringResource(R.string.language_title),
                            tint = YiColors.TextSecondary
                        )
                    }
                    IconButton(onClick = onLogout) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = stringResource(R.string.action_logout),
                            tint = YiColors.TextSecondary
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
        ) {
            if (isLoading && devices.isNotEmpty()) {
                LinearProgressIndicator(
                    color = YiColors.Accent,
                    trackColor = YiColors.Surface,
                    modifier = Modifier.fillMaxWidth().height(2.dp)
                )
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    isLoading && devices.isEmpty() -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = YiColors.Accent)
                            Text(stringResource(R.string.cameras_loading), color = YiColors.TextSecondary)
                        }
                    }

                    !errorMessage.isNullOrBlank() && devices.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = errorMessage,
                                color = YiColors.Danger,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Button(onClick = onRefresh) {
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }

                    devices.isEmpty() -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Videocam,
                                contentDescription = null,
                                tint = YiColors.TextSecondary,
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = stringResource(R.string.cameras_empty_title),
                                color = YiColors.TextPrimary,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.cameras_empty_subtitle, regionLabel),
                                color = YiColors.TextSecondary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    else -> {
                        val sortedDevices = remember(devices) {
                            devices.sortedByDescending { it.online }
                        }
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (!errorMessage.isNullOrBlank()) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = YiColors.Danger.copy(alpha = 0.14f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = errorMessage,
                                            color = YiColors.Danger,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                            }

                            items(sortedDevices, key = { it.uid }) { device ->
                                CameraDeviceCard(
                                    device = device,
                                    onClick = { onOpenDevice(device) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (pinPromptDevice != null) {
        var pinInput by rememberSaveable(pinPromptDevice.uid) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!isVerifyingPin) onDismissPin() },
            containerColor = YiColors.SurfaceElevated,
            title = { Text(stringResource(R.string.camera_pin_title), color = YiColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.camera_pin_desc, pinPromptDevice.name),
                        color = YiColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        label = { Text(stringResource(R.string.camera_pin_label)) },
                        singleLine = true,
                        enabled = !isVerifyingPin
                    )
                    if (!pinError.isNullOrBlank()) {
                        Text(pinError, color = YiColors.Danger, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onSubmitPin(pinInput) },
                    enabled = !isVerifyingPin && pinInput.isNotBlank()
                ) {
                    if (isVerifyingPin) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.action_open))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissPin, enabled = !isVerifyingPin) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun CameraDeviceCard(
    device: YiDevice,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val lastSeenFmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
    val statusLine = remember(device.online, device.lastOnlineTimeMs, device.model, device.transportType, context) {
        buildString {
            if (device.online) {
                append(context.getString(R.string.camera_status_online))
            } else {
                append(context.getString(R.string.camera_status_offline))
                if (device.lastOnlineTimeMs > 0L) {
                    append(" · ")
                    append(context.getString(R.string.camera_last_seen_fmt, lastSeenFmt.format(Date(device.lastOnlineTimeMs))))
                }
            }
            if (device.model.isNotBlank()) append(" · ${device.model}")
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = YiColors.Surface,
        border = BorderStroke(
            1.dp,
            if (device.online) YiColors.Border else YiColors.Border.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (device.online) 1f else 0.72f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(YiColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (device.online) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff,
                    contentDescription = null,
                    tint = if (device.online) YiColors.Accent else YiColors.Offline,
                    modifier = Modifier.size(26.dp)
                )
            }

            Spacer(Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (device.online) YiColors.Online else YiColors.Offline)
                    )
                    Text(
                        text = device.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = YiColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (device.hasPincode) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "PIN",
                            tint = YiColors.Warning,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = YiColors.SurfaceElevated
                    ) {
                        Text(
                            text = device.transportType.label,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = YiColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                    if (device.likelySupportsPtz) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = YiColors.AccentDim
                        ) {
                            Text(
                                text = "PTZ",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = YiColors.Accent,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                Text(
                    text = statusLine,
                    fontSize = 12.sp,
                    color = if (device.online) YiColors.TextSecondary else YiColors.Offline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = buildString {
                        append(device.showDid.ifBlank { device.uid })
                        if (device.firmwareVersion.isNotBlank()) append(" · fw ${device.firmwareVersion}")
                    },
                    fontSize = 11.sp,
                    color = YiColors.TextSecondary.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(8.dp))

            Surface(
                shape = CircleShape,
                color = if (device.online) YiColors.AccentDim else YiColors.SurfaceElevated,
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.camera_watch),
                        tint = if (device.online) YiColors.Accent else YiColors.Offline,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
