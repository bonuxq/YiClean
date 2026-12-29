package com.bonux.yihome

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.bonux.yihome.ui.AddCameraScreen
import com.bonux.yihome.ui.AppLocaleHelper
import com.bonux.yihome.ui.AppViewModel
import com.bonux.yihome.ui.CameraListScreen
import com.bonux.yihome.ui.CameraPlayerScreen
import com.bonux.yihome.ui.IncomingSharesDialog
import com.bonux.yihome.ui.LanguagePickerDialog
import com.bonux.yihome.ui.LoginScreen
import com.bonux.yihome.ui.ManageDialogState
import com.bonux.yihome.ui.ManagePinDialog
import com.bonux.yihome.ui.RenameCameraDialog
import com.bonux.yihome.ui.ShareCameraDialog
import com.bonux.yihome.ui.UnbindCameraDialog
import com.bonux.yihome.ui.YiCleanTheme

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            YiCleanTheme {
                val state by viewModel.state.collectAsState()
                val session = state.session
                val activeDevice = state.activeDevice
                val pairingTarget = state.pairingTarget
                var showLanguageDialog by remember { mutableStateOf(false) }
                val currentLanguage = remember { AppLocaleHelper.getSavedLanguage(this@MainActivity) }

                when {
                    session == null -> LoginScreen(
                        initialEmail = state.lastEmail,
                        selectedRegion = state.selectedRegion,
                        isLoading = state.isLoggingIn,
                        errorMessage = state.loginError?.asString(),
                        onSelectRegion = viewModel::selectRegion,
                        onOpenLanguage = { showLanguageDialog = true },
                        onLogin = viewModel::login
                    )

                    pairingTarget != null -> AddCameraScreen(
                        target = pairingTarget,
                        onRequestBindKey = viewModel::requestBindKey,
                        onPollBindKey = viewModel::pollBindKey,
                        onFinishRename = viewModel::finishPairingRename,
                        onClose = viewModel::closePairing
                    )

                    activeDevice != null -> CameraPlayerScreen(
                        device = activeDevice,
                        allDevices = state.devices,
                        isRefreshingPassword = state.isRefreshingDevicePassword,
                        feedbackMessage = state.feedbackMessage?.asString(),
                        onConsumeFeedback = viewModel::clearFeedback,
                        onBack = viewModel::closePlayer,
                        onSwitchDevice = viewModel::openDevice,
                        onPasswordInvalid = viewModel::requestPinForActiveDevice,
                        onFetchCloudAlerts = viewModel::fetchCloudAlertsForDevice,
                        onRenameDevice = { viewModel.openRenameDialog(activeDevice) },
                        onManagePin = { viewModel.openManagePinDialog(activeDevice) },
                        onSwitchWifi = { viewModel.openSwitchWifi(activeDevice) },
                        onShareDevice = { viewModel.openShareDialog(activeDevice) },
                        onUnbindDevice = { viewModel.openUnbindDialog(activeDevice) }
                    )

                    else -> CameraListScreen(
                        session = session,
                        devices = state.devices,
                        incomingSharesCount = state.incomingShares.size,
                        isLoading = state.isLoadingDevices,
                        errorMessage = state.devicesError?.asString(),
                        feedbackMessage = state.feedbackMessage?.asString(),
                        pinPromptDevice = state.pinPromptDevice,
                        pinError = state.pinError?.asString(),
                        isVerifyingPin = state.isVerifyingPin,
                        onRefresh = viewModel::refreshDevices,
                        onAddCamera = viewModel::openAddCamera,
                        onOpenIncomingShares = viewModel::openIncomingSharesDialog,
                        onOpenLanguage = { showLanguageDialog = true },
                        onOpenDevice = viewModel::openDevice,
                        onRenameDevice = viewModel::openRenameDialog,
                        onManagePin = viewModel::openManagePinDialog,
                        onSwitchWifi = viewModel::openSwitchWifi,
                        onShareDevice = viewModel::openShareDialog,
                        onUnbindDevice = viewModel::openUnbindDialog,
                        onDismissPin = viewModel::dismissPinDialog,
                        onSubmitPin = viewModel::submitDevicePin,
                        onConsumeFeedback = viewModel::clearFeedback,
                        onLogout = { viewModel.logout() }
                    )
                }

                // Shared account-level management dialogs (accessible from both list & player)
                when (val dlg = state.manageDialog) {
                    is ManageDialogState.Rename -> RenameCameraDialog(
                        device = dlg.device,
                        isBusy = state.isManageBusy,
                        error = state.manageError?.asString(),
                        onDismiss = viewModel::dismissManageDialog,
                        onConfirm = { newName -> viewModel.renameDevice(dlg.device, newName) }
                    )

                    is ManageDialogState.ManagePin -> ManagePinDialog(
                        device = dlg.device,
                        isBusy = state.isManageBusy,
                        error = state.manageError?.asString(),
                        onDismiss = viewModel::dismissManageDialog,
                        onSubmit = { oldPin, newPin -> viewModel.updateDevicePin(dlg.device, oldPin, newPin) }
                    )

                    is ManageDialogState.Unbind -> UnbindCameraDialog(
                        device = dlg.device,
                        isBusy = state.isManageBusy,
                        error = state.manageError?.asString(),
                        onDismiss = viewModel::dismissManageDialog,
                        onConfirm = { viewModel.unbindDevice(dlg.device) }
                    )

                    is ManageDialogState.Share -> ShareCameraDialog(
                        device = dlg.device,
                        shares = state.outgoingShares,
                        isLoadingShares = state.isLoadingShares,
                        isBusy = state.isManageBusy,
                        shareQrPayload = state.shareQrPayload,
                        isGeneratingQr = state.isGeneratingShareQr,
                        error = state.manageError?.asString(),
                        onDismiss = viewModel::dismissManageDialog,
                        onInviteEmail = { email, right -> viewModel.inviteShareByEmail(dlg.device.uid, email, right) },
                        onGenerateQr = { right -> viewModel.generateShareQr(dlg.device.uid, right) },
                        onRevokeShare = { shareId -> viewModel.revokeShare(shareId, dlg.device.uid) }
                    )

                    is ManageDialogState.IncomingShares -> IncomingSharesDialog(
                        shares = state.incomingShares,
                        isLoading = state.isLoadingShares,
                        isBusy = state.isManageBusy,
                        error = state.manageError?.asString(),
                        onDismiss = viewModel::dismissManageDialog,
                        onAccept = { id -> viewModel.respondIncomingShare(id, accept = true) },
                        onDecline = { id -> viewModel.respondIncomingShare(id, accept = false) }
                    )

                    null -> Unit
                }

                if (showLanguageDialog) {
                    LanguagePickerDialog(
                        selected = currentLanguage,
                        onSelect = { lang ->
                            showLanguageDialog = false
                            if (lang != currentLanguage) {
                                AppLocaleHelper.saveLanguage(this@MainActivity, lang)
                                recreate()
                            }
                        },
                        onDismiss = { showLanguageDialog = false }
                    )
                }
            }
        }
    }
}
