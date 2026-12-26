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
import kotlin.math.roundToInt

@Composable
fun CameraSettingsDialog(
    device: YiDevice,
    deviceInfo: CameraDeviceInfo?,
    onDismiss: () -> Unit,
    onRefreshInfo: () -> Unit,
    onSetCameraEnabled: (Boolean) -> Unit,
    onSetLedEnabled: (Boolean) -> Unit,
    onSetImageFlip: (Boolean) -> Unit,
    onSetDayNightMode: (Int) -> Unit,
    onSetSpeakerVolume: (Int) -> Unit,
    onFormatSd: () -> Unit,
    onReboot: () -> Unit
) {
    val context = LocalContext.current
    var confirmFormat by remember { mutableStateOf(false) }
    var confirmReboot by remember { mutableStateOf(false) }
    var volumeSlider by remember { mutableFloatStateOf((deviceInfo?.speakerVolume ?: 60).toFloat()) }

    LaunchedEffect(deviceInfo?.speakerVolume) {
        if (deviceInfo != null && deviceInfo.speakerVolume > 0) {
            volumeSlider = deviceInfo.speakerVolume.toFloat().coerceIn(0f, 100f)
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
                        }
                    }
                }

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

                HorizontalDivider(color = YiColors.Border)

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
                            FilterChip(
                                selected = selected,
                                onClick = { onSetDayNightMode(mode) },
                                label = { Text(stringResource(labelRes), fontSize = 12.sp) },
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

                // Maintenance actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { confirmFormat = true },
                        border = BorderStroke(1.dp, YiColors.Warning),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.Warning),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.settings_format_sd), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { confirmReboot = true },
                        border = BorderStroke(1.dp, YiColors.Danger),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = YiColors.Danger),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.settings_reboot), fontSize = 12.sp)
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
