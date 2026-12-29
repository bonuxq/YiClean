package com.bonux.yihome.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bonux.yihome.R
import com.bonux.yihome.cloud.CameraDeviceInfo
import com.bonux.yihome.cloud.YiDevice
import com.bonux.yihome.p2p.YiIoCtrl
import kotlin.math.roundToInt

@Composable
fun CameraSettingsDialog(
    device: YiDevice,
    deviceInfo: CameraDeviceInfo?,
    onDismiss: () -> Unit,
    onRefreshInfo: () -> Unit,
    // General P2P
    onSetCameraEnabled: (Boolean) -> Unit,
    onSetLedEnabled: (Boolean) -> Unit,
    onSetImageFlip: (Boolean) -> Unit,
    onSetLdcEnabled: (Boolean) -> Unit,
    onSetMicEnabled: (Boolean) -> Unit,
    onSetDayNightMode: (Int) -> Unit,
    onSetSpeakerVolume: (Int) -> Unit,
    // Recording & microSD
    onSetRecordMode: (Int) -> Unit,
    onSafeEjectSd: () -> Unit,
    onFormatSd: () -> Unit,
    // Detection & Alerts
    onSetMotionDetection: (Boolean) -> Unit,
    onSetAlarmSensitivity: (Int) -> Unit,
    onSetHumanDetection: (Boolean) -> Unit,
    onSetBabyCrying: (Boolean) -> Unit,
    onSetAbnormalSound: (Boolean) -> Unit,
    onSetAlarmRing: (Boolean) -> Unit,
    // Network & Account
    onRename: () -> Unit,
    onManagePin: () -> Unit,
    onSwitchWifi: () -> Unit,
    onShare: () -> Unit,
    onReboot: () -> Unit,
    onUnbind: () -> Unit
) {
    val context = LocalContext.current
    var confirmFormat by remember { mutableStateOf(false) }
    var confirmEject by remember { mutableStateOf(false) }
    var confirmReboot by remember { mutableStateOf(false) }
    var volumeSlider by remember { mutableFloatStateOf((deviceInfo?.speakerVolume ?: 60).toFloat()) }
    var motionLocalToggle by remember { mutableStateOf(deviceInfo?.alarmState != 0) }

    LaunchedEffect(deviceInfo?.speakerVolume) {
        if (deviceInfo != null && deviceInfo.speakerVolume > 0) {
            volumeSlider = deviceInfo.speakerVolume.toFloat().coerceIn(0f, 100f)
        }
    }
    LaunchedEffect(deviceInfo?.alarmState) {
        if (deviceInfo != null && deviceInfo.alarmState >= 0) {
            motionLocalToggle = deviceInfo.alarmState == 1
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = YiColors.SurfaceElevated,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.settings_title), color = YiColors.TextPrimary, fontSize = 18.sp)
                TextButton(onClick = onRefreshInfo) {
                    Text(stringResource(R.string.action_refresh), fontSize = 12.sp)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Info & Telemetry card
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = YiColors.Surface,
                    border = BorderStroke(1.dp, YiColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = device.name,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = YiColors.TextPrimary
                        )
                        Text(
                            text = stringResource(
                                R.string.settings_model_fw_fmt,
                                device.model.ifBlank { "-" },
                                device.firmwareVersion.ifBlank { "-" }
                            ),
                            fontSize = 11.sp,
                            color = YiColors.TextSecondary
                        )
                        if (device.ssid.isNotBlank() || device.localIp.isNotBlank()) {
                            Text(
                                text = stringResource(
                                    R.string.settings_network_fmt,
                                    device.ssid.ifBlank { "-" },
                                    device.localIp.ifBlank { "-" }
                                ),
                                fontSize = 11.sp,
                                color = YiColors.TextSecondary
                            )
                        }
                        Text(
                            text = stringResource(
                                R.string.settings_sd_fmt,
                                deviceInfo?.formatTfStatus(context) ?: stringResource(R.string.sd_status_loading)
                            ),
                            fontSize = 11.sp,
                            color = YiColors.TextSecondary
                        )
                        if (deviceInfo != null) {
                            Text(
                                text = stringResource(
                                    R.string.settings_clock_hw_fmt,
                                    if (deviceInfo.isUtc) "UTC" else "GMT+8",
                                    deviceInfo.hardwareVersion
                                ),
                                fontSize = 11.sp,
                                color = YiColors.TextSecondary
                            )
                            val telemetryParts = buildList {
                                if (deviceInfo.signalQuality > 0) {
                                    add(context.getString(R.string.settings_signal_fmt, deviceInfo.signalQuality))
                                }
                                if (deviceInfo.batteryPercent > 0) {
                                    add(context.getString(R.string.settings_battery_fmt, deviceInfo.batteryPercent))
                                }
                                if (deviceInfo.lossRate > 0) {
                                    add(context.getString(R.string.settings_loss_fmt, deviceInfo.lossRate))
                                }
                            }
                            if (telemetryParts.isNotEmpty()) {
                                Text(
                                    text = telemetryParts.joinToString(" · "),
                                    fontSize = 11.sp,
                                    color = YiColors.Accent
                                )
                            }
                        }
                    }
                }

                // --- Section 1: General ---
                SectionHeader(stringResource(R.string.settings_section_general))

                SettingSwitchRow(
                    title = stringResource(R.string.settings_camera_on),
                    subtitle = stringResource(R.string.settings_camera_on_sub),
                    checked = !(deviceInfo?.cameraOff ?: false),
                    onCheckedChange = onSetCameraEnabled
                )

                SettingSwitchRow(
                    title = stringResource(R.string.settings_led_on),
                    subtitle = stringResource(R.string.settings_led_on_sub),
                    checked = !(deviceInfo?.ledOff ?: false),
                    onCheckedChange = onSetLedEnabled
                )

                SettingSwitchRow(
                    title = stringResource(R.string.settings_flip),
                    subtitle = stringResource(R.string.settings_flip_sub),
                    checked = deviceInfo?.flipped ?: false,
                    onCheckedChange = onSetImageFlip
                )

                SettingSwitchRow(
                    title = stringResource(R.string.settings_ldc),
                    subtitle = stringResource(R.string.settings_ldc_sub),
                    checked = deviceInfo?.isLdcEnabled ?: false,
                    onCheckedChange = onSetLdcEnabled
                )

                SettingSwitchRow(
                    title = stringResource(R.string.settings_cam_mic),
                    subtitle = stringResource(R.string.settings_cam_mic_sub),
                    checked = deviceInfo?.isMicEnabled ?: true,
                    onCheckedChange = onSetMicEnabled
                )

                // IR Night Vision
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.settings_ir_title),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = YiColors.TextPrimary
                    )
                    val curMode = deviceInfo?.dayNightMode ?: 1
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            1 to R.string.settings_ir_auto,
                            3 to R.string.settings_ir_on,
                            2 to R.string.settings_ir_off
                        ).forEach { (mode, labelRes) ->
                            val selected = curMode == mode
                            SettingsChip(
                                label = stringResource(labelRes),
                                selected = selected,
                                onClick = { onSetDayNightMode(mode) }
                            )
                        }
                    }
                }

                // Speaker Volume
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.settings_speaker_vol),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = YiColors.TextPrimary
                        )
                        Text(
                            text = "${volumeSlider.roundToInt()}%",
                            fontSize = 12.sp,
                            color = YiColors.Accent
                        )
                    }
                    Slider(
                        value = volumeSlider,
                        onValueChange = { volumeSlider = it },
                        onValueChangeFinished = { onSetSpeakerVolume(volumeSlider.roundToInt()) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = YiColors.Accent,
                            activeTrackColor = YiColors.Accent,
                            inactiveTrackColor = YiColors.Border
                        )
                    )
                }

                HorizontalDivider(color = YiColors.Border)

                // --- Section 2: Recording & microSD ---
                SectionHeader(stringResource(R.string.settings_section_sd))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.settings_record_mode_title),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = YiColors.TextPrimary
                    )
                    val recMode = deviceInfo?.recordMode ?: YiIoCtrl.RECORD_MODE_CONTINUOUS
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SettingsChip(
                            label = stringResource(R.string.settings_record_continuous),
                            selected = recMode == YiIoCtrl.RECORD_MODE_CONTINUOUS,
                            onClick = { onSetRecordMode(YiIoCtrl.RECORD_MODE_CONTINUOUS) }
                        )
                        SettingsChip(
                            label = stringResource(R.string.settings_record_event),
                            selected = recMode == YiIoCtrl.RECORD_MODE_EVENT,
                            onClick = { onSetRecordMode(YiIoCtrl.RECORD_MODE_EVENT) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (deviceInfo?.hasSdCard == true || deviceInfo?.safeRemoveSdSupported == true) {
                        OutlinedButton(
                            onClick = { confirmEject = true },
                            border = BorderStroke(1.dp, YiColors.Border),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.TextPrimary),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.settings_eject_sd), fontSize = 12.sp)
                        }
                    }
                    OutlinedButton(
                        onClick = { confirmFormat = true },
                        border = BorderStroke(1.dp, YiColors.Warning),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.Warning),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.settings_format_sd), fontSize = 12.sp)
                    }
                }

                HorizontalDivider(color = YiColors.Border)

                // --- Section 3: Detection & Alerts ---
                SectionHeader(stringResource(R.string.settings_section_detection))

                SettingSwitchRow(
                    title = stringResource(R.string.settings_motion_detect),
                    subtitle = stringResource(R.string.settings_motion_detect_sub),
                    checked = motionLocalToggle,
                    onCheckedChange = {
                        motionLocalToggle = it
                        onSetMotionDetection(it)
                    }
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.settings_sensitivity_title),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = YiColors.TextPrimary
                    )
                    val sens = deviceInfo?.alarmSensitivity ?: YiIoCtrl.SENSITIVITY_MEDIUM
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            YiIoCtrl.SENSITIVITY_LOW to R.string.settings_sensitivity_low,
                            YiIoCtrl.SENSITIVITY_MEDIUM to R.string.settings_sensitivity_med,
                            YiIoCtrl.SENSITIVITY_HIGH to R.string.settings_sensitivity_high
                        ).forEach { (lvl, labelRes) ->
                            SettingsChip(
                                label = stringResource(labelRes),
                                selected = sens == lvl,
                                onClick = { onSetAlarmSensitivity(lvl) }
                            )
                        }
                    }
                }

                SettingSwitchRow(
                    title = stringResource(R.string.settings_human_detect),
                    subtitle = stringResource(R.string.settings_human_detect_sub),
                    checked = deviceInfo?.isHumanDetectEnabled ?: false,
                    onCheckedChange = onSetHumanDetection
                )

                if (deviceInfo == null || deviceInfo.isBabyCryingSupported) {
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_baby_crying),
                        subtitle = stringResource(R.string.settings_baby_crying_sub),
                        checked = deviceInfo?.isBabyCryingEnabled ?: false,
                        onCheckedChange = onSetBabyCrying
                    )
                }

                if (deviceInfo == null || deviceInfo.isAbnormalSoundSupported) {
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_abnormal_sound),
                        subtitle = stringResource(R.string.settings_abnormal_sound_sub),
                        checked = deviceInfo?.isAbnormalSoundEnabled ?: false,
                        onCheckedChange = onSetAbnormalSound
                    )
                }

                if (deviceInfo == null || deviceInfo.isAlarmRingSupported) {
                    SettingSwitchRow(
                        title = stringResource(R.string.settings_alarm_ring),
                        subtitle = stringResource(R.string.settings_alarm_ring_sub),
                        checked = deviceInfo?.isAlarmRingEnabled ?: false,
                        onCheckedChange = onSetAlarmRing
                    )
                }

                HorizontalDivider(color = YiColors.Border)

                // --- Section 4: Network & Account ---
                SectionHeader(stringResource(R.string.settings_section_account))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onRename()
                        },
                        border = BorderStroke(1.dp, YiColors.Border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.TextPrimary),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.manage_rename_short), fontSize = 12.sp)
                    }
                    if (!device.isShared) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onManagePin()
                            },
                            border = BorderStroke(1.dp, YiColors.Border),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.TextPrimary),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.manage_pin_short), fontSize = 12.sp)
                        }
                    }
                }

                if (!device.isShared) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onSwitchWifi()
                            },
                            border = BorderStroke(1.dp, YiColors.Border),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.TextPrimary),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.pairing_switch_wifi_short), fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onShare()
                            },
                            border = BorderStroke(1.dp, YiColors.Border),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.TextPrimary),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.share_short), fontSize = 12.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { confirmReboot = true },
                        border = BorderStroke(1.dp, YiColors.Warning),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.Warning),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.settings_reboot), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onUnbind()
                        },
                        border = BorderStroke(1.dp, YiColors.Danger),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.Danger),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.manage_unbind_short), fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_done))
            }
        }
    )

    if (confirmEject) {
        AlertDialog(
            onDismissRequest = { confirmEject = false },
            containerColor = YiColors.SurfaceElevated,
            title = { Text(stringResource(R.string.settings_eject_confirm_title), color = YiColors.TextPrimary) },
            text = {
                Text(
                    text = stringResource(R.string.settings_eject_confirm_body),
                    color = YiColors.TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmEject = false
                        onSafeEjectSd()
                    }
                ) {
                    Text(stringResource(R.string.settings_eject_sd), color = YiColors.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEject = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (confirmFormat) {
        AlertDialog(
            onDismissRequest = { confirmFormat = false },
            containerColor = YiColors.SurfaceElevated,
            title = { Text(stringResource(R.string.settings_format_confirm_title), color = YiColors.Warning) },
            text = {
                Text(
                    text = stringResource(R.string.settings_format_confirm_body),
                    color = YiColors.TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmFormat = false
                        onFormatSd()
                    }
                ) {
                    Text(stringResource(R.string.settings_format_confirm_btn), color = YiColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmFormat = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (confirmReboot) {
        AlertDialog(
            onDismissRequest = { confirmReboot = false },
            containerColor = YiColors.SurfaceElevated,
            title = { Text(stringResource(R.string.settings_reboot_confirm_title), color = YiColors.TextPrimary) },
            text = {
                Text(
                    text = stringResource(R.string.settings_reboot_confirm_body),
                    color = YiColors.TextSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReboot = false
                        onReboot()
                        onDismiss()
                    }
                ) {
                    Text(stringResource(R.string.settings_reboot_confirm_btn), color = YiColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReboot = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = YiColors.Accent
    )
}

@Composable
private fun SettingsChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 12.sp) },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = YiColors.Surface,
            labelColor = YiColors.TextSecondary,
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

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = YiColors.TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = YiColors.TextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = YiColors.TextPrimary,
                checkedTrackColor = YiColors.Accent
            )
        )
    }
}
