package com.bonux.yihome.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bonux.yihome.R
import com.bonux.yihome.cloud.QrCodeGenerator
import com.bonux.yihome.cloud.ShareRecord
import com.bonux.yihome.cloud.YiCloudClient
import com.bonux.yihome.cloud.YiDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun RenameCameraDialog(
    device: YiDevice,
    isBusy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var nameInput by rememberSaveable(device.uid) { mutableStateOf(device.name) }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        containerColor = YiColors.SurfaceElevated,
        title = { Text(stringResource(R.string.manage_rename_title), color = YiColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text(stringResource(R.string.manage_rename_label)) },
                    singleLine = true,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!error.isNullOrBlank()) {
                    Text(error, color = YiColors.Danger, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(nameInput) },
                enabled = !isBusy && nameInput.trim().isNotBlank()
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.action_save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun ManagePinDialog(
    device: YiDevice,
    isBusy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (oldPin: String, newPin: String) -> Unit
) {
    var removeMode by remember(device.uid) { mutableStateOf(false) }
    var oldPin by rememberSaveable(device.uid) { mutableStateOf("") }
    var newPin by rememberSaveable(device.uid) { mutableStateOf("") }
    var confirmPin by rememberSaveable(device.uid) { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    val pinLengthErr = stringResource(R.string.manage_pin_length_error)
    val pinMismatchErr = stringResource(R.string.manage_pin_mismatch)
    val oldPinRequiredErr = stringResource(R.string.manage_pin_old_required)

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        containerColor = YiColors.SurfaceElevated,
        title = {
            Text(
                text = stringResource(
                    if (device.hasPincode) R.string.manage_pin_change_title else R.string.manage_pin_set_title
                ),
                color = YiColors.TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = device.name,
                    fontSize = 12.sp,
                    color = YiColors.TextSecondary
                )

                if (device.hasPincode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !removeMode,
                            onClick = {
                                removeMode = false
                                localError = null
                            },
                            label = { Text(stringResource(R.string.manage_pin_mode_change), fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = YiColors.Surface,
                                selectedContainerColor = YiColors.AccentDim,
                                selectedLabelColor = YiColors.Accent
                            )
                        )
                        FilterChip(
                            selected = removeMode,
                            onClick = {
                                removeMode = true
                                localError = null
                            },
                            label = { Text(stringResource(R.string.manage_pin_mode_remove), fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = YiColors.Surface,
                                selectedContainerColor = YiColors.Danger.copy(alpha = 0.2f),
                                selectedLabelColor = YiColors.Danger
                            )
                        )
                    }

                    OutlinedTextField(
                        value = oldPin,
                        onValueChange = { if (it.length <= 6) oldPin = it.filter { c -> c.isDigit() } },
                        label = { Text(stringResource(R.string.manage_pin_old_label)) },
                        singleLine = true,
                        enabled = !isBusy,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!removeMode) {
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 6) newPin = it.filter { c -> c.isDigit() } },
                        label = { Text(stringResource(R.string.manage_pin_new_label)) },
                        singleLine = true,
                        enabled = !isBusy,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { if (it.length <= 6) confirmPin = it.filter { c -> c.isDigit() } },
                        label = { Text(stringResource(R.string.manage_pin_confirm_label)) },
                        singleLine = true,
                        enabled = !isBusy,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val shownError = localError ?: error
                if (!shownError.isNullOrBlank()) {
                    Text(shownError, color = YiColors.Danger, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (device.hasPincode && oldPin.length < 4) {
                        localError = oldPinRequiredErr
                        return@Button
                    }
                    if (removeMode) {
                        localError = null
                        onSubmit(oldPin, "")
                    } else {
                        if (newPin.length < 4) {
                            localError = pinLengthErr
                            return@Button
                        }
                        if (newPin != confirmPin) {
                            localError = pinMismatchErr
                            return@Button
                        }
                        localError = null
                        onSubmit(if (device.hasPincode) oldPin else "", newPin)
                    }
                },
                enabled = !isBusy,
                colors = if (removeMode) {
                    ButtonDefaults.buttonColors(containerColor = YiColors.Danger)
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(
                        stringResource(
                            if (removeMode) R.string.manage_pin_remove_btn else R.string.action_save
                        )
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun UnbindCameraDialog(
    device: YiDevice,
    isBusy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        containerColor = YiColors.SurfaceElevated,
        title = { Text(stringResource(R.string.manage_unbind_title), color = YiColors.Danger) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.manage_unbind_body, device.name),
                    color = YiColors.TextSecondary,
                    fontSize = 13.sp
                )
                if (!error.isNullOrBlank()) {
                    Text(error, color = YiColors.Danger, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = YiColors.Danger)
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.manage_unbind_confirm))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun ShareCameraDialog(
    device: YiDevice,
    shares: List<ShareRecord>,
    isLoadingShares: Boolean,
    isBusy: Boolean,
    shareQrPayload: String?,
    isGeneratingQr: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onInviteEmail: (email: String, shareRight: Int) -> Unit,
    onGenerateQr: (shareRight: Int) -> Unit,
    onRevokeShare: (shareId: Int) -> Unit
) {
    var emailInput by rememberSaveable(device.uid) { mutableStateOf("") }
    var shareRight by rememberSaveable(device.uid) { mutableIntStateOf(YiCloudClient.SHARE_RIGHT_LIVE_AND_ACTIVITY) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(shareQrPayload) {
        qrBitmap?.recycle()
        qrBitmap = if (!shareQrPayload.isNullOrBlank()) {
            withContext(Dispatchers.Default) { QrCodeGenerator.generateBitmap(shareQrPayload, 560) }
        } else {
            null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            qrBitmap?.recycle()
            qrBitmap = null
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        containerColor = YiColors.SurfaceElevated,
        title = { Text(stringResource(R.string.share_title), color = YiColors.TextPrimary, fontSize = 18.sp) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = device.name,
                    fontSize = 12.sp,
                    color = YiColors.TextSecondary
                )

                // Permission level selector
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = shareRight == YiCloudClient.SHARE_RIGHT_LIVE_AND_ACTIVITY,
                        onClick = { shareRight = YiCloudClient.SHARE_RIGHT_LIVE_AND_ACTIVITY },
                        label = { Text(stringResource(R.string.share_right_full), fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = YiColors.Surface,
                            selectedContainerColor = YiColors.AccentDim,
                            selectedLabelColor = YiColors.Accent
                        )
                    )
                    FilterChip(
                        selected = shareRight == YiCloudClient.SHARE_RIGHT_LIVE_ONLY,
                        onClick = { shareRight = YiCloudClient.SHARE_RIGHT_LIVE_ONLY },
                        label = { Text(stringResource(R.string.share_right_live_only), fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = YiColors.Surface,
                            selectedContainerColor = YiColors.AccentDim,
                            selectedLabelColor = YiColors.Accent
                        )
                    )
                }

                // Invite by Yi account email
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { emailInput = it },
                    label = { Text(stringResource(R.string.share_email_label)) },
                    singleLine = true,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            onInviteEmail(emailInput, shareRight)
                            emailInput = ""
                        },
                        enabled = !isBusy && emailInput.contains("@"),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.share_invite_btn), fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { onGenerateQr(shareRight) },
                        enabled = !isGeneratingQr && !isBusy,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.share_qr_btn), fontSize = 12.sp)
                    }
                }

                if (isGeneratingQr) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                } else if (qrBitmap != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .aspectRatio(1f)
                    ) {
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "Share QR",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (!error.isNullOrBlank()) {
                    Text(error, color = YiColors.Danger, fontSize = 12.sp)
                }

                HorizontalDivider(color = YiColors.Border)

                Text(
                    text = stringResource(R.string.share_current_list),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = YiColors.TextPrimary
                )

                when {
                    isLoadingShares -> {
                        Box(modifier = Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                    shares.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.share_none),
                            fontSize = 12.sp,
                            color = YiColors.TextSecondary
                        )
                    }
                    else -> {
                        shares.forEach { rec ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = YiColors.Surface,
                                border = BorderStroke(1.dp, YiColors.Border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = rec.email.ifBlank { "#${rec.shareId}" },
                                            fontSize = 13.sp,
                                            color = YiColors.TextPrimary
                                        )
                                        Text(
                                            text = stringResource(
                                                if (rec.status == 2) R.string.share_status_active else R.string.share_status_pending
                                            ),
                                            fontSize = 11.sp,
                                            color = if (rec.status == 2) YiColors.Online else YiColors.Warning
                                        )
                                    }
                                    IconButton(
                                        onClick = { onRevokeShare(rec.shareId) },
                                        enabled = !isBusy
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = stringResource(R.string.share_revoke),
                                            tint = YiColors.Danger,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
fun IncomingSharesDialog(
    shares: List<ShareRecord>,
    isLoading: Boolean,
    isBusy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onAccept: (Int) -> Unit,
    onDecline: (Int) -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        containerColor = YiColors.SurfaceElevated,
        title = { Text(stringResource(R.string.share_incoming_title), color = YiColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!error.isNullOrBlank()) {
                    Text(error, color = YiColors.Danger, fontSize = 12.sp)
                }
                when {
                    isLoading -> {
                        Box(modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        }
                    }
                    shares.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.share_incoming_empty),
                            fontSize = 13.sp,
                            color = YiColors.TextSecondary
                        )
                    }
                    else -> {
                        shares.forEach { rec ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = YiColors.Surface,
                                border = BorderStroke(1.dp, YiColors.Border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.share_from_fmt, rec.email.ifBlank { "#${rec.shareId}" }),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = YiColors.TextPrimary
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { onAccept(rec.shareId) },
                                            enabled = !isBusy,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(stringResource(R.string.share_accept), fontSize = 12.sp)
                                        }
                                        OutlinedButton(
                                            onClick = { onDecline(rec.shareId) },
                                            enabled = !isBusy,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(stringResource(R.string.share_decline), fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}
