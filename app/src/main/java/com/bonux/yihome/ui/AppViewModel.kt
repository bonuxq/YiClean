package com.bonux.yihome.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bonux.yihome.R
import com.bonux.yihome.YiCleanApp
import com.bonux.yihome.cloud.BindCheckResult
import com.bonux.yihome.cloud.CameraAlertEvent
import com.bonux.yihome.cloud.ShareRecord
import com.bonux.yihome.cloud.YiCloudClient
import com.bonux.yihome.cloud.YiCloudException
import com.bonux.yihome.cloud.YiDevice
import com.bonux.yihome.cloud.YiRegion
import com.bonux.yihome.cloud.YiSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface PairingTarget {
    data object NewCamera : PairingTarget
    data class SwitchWifi(val device: YiDevice) : PairingTarget
}

sealed interface ManageDialogState {
    data class Rename(val device: YiDevice) : ManageDialogState
    data class ManagePin(val device: YiDevice) : ManageDialogState
    data class Unbind(val device: YiDevice) : ManageDialogState
    data class Share(val device: YiDevice) : ManageDialogState
    data object IncomingShares : ManageDialogState
}

data class AppUiState(
    val session: YiSession? = null,
    val lastEmail: String = "",
    val selectedRegion: YiRegion = YiRegion.EUROPE,
    val isLoggingIn: Boolean = false,
    val loginError: UiText? = null,
    val devices: List<YiDevice> = emptyList(),
    val isLoadingDevices: Boolean = false,
    val devicesError: UiText? = null,
    val activeDevice: YiDevice? = null,
    val isRefreshingDevicePassword: Boolean = false,
    val pinPromptDevice: YiDevice? = null,
    val pinError: UiText? = null,
    val isVerifyingPin: Boolean = false,
    // Pairing & Switch Wi-Fi
    val pairingTarget: PairingTarget? = null,
    // Account-level management dialogs
    val manageDialog: ManageDialogState? = null,
    val isManageBusy: Boolean = false,
    val manageError: UiText? = null,
    // Sharing state
    val outgoingShares: List<ShareRecord> = emptyList(),
    val incomingShares: List<ShareRecord> = emptyList(),
    val isLoadingShares: Boolean = false,
    val shareQrPayload: String? = null,
    val isGeneratingShareQr: Boolean = false,
    // Global one-shot feedback banner/snackbar
    val feedbackMessage: UiText? = null
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as YiCleanApp
    private val store = app.sessionStore
    private val cloud = app.cloudClient
    private val passwordRetryCountByUid = mutableMapOf<String, Int>()

    private val _state = MutableStateFlow(
        AppUiState(
            session = store.loadSession(),
            lastEmail = store.getLastEmail(),
            selectedRegion = store.getLastRegion()
        )
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    init {
        if (_state.value.session != null) {
            refreshDevices()
        }
    }

    fun selectRegion(region: YiRegion) {
        _state.update { it.copy(selectedRegion = region, loginError = null) }
    }

    fun clearFeedback() {
        _state.update { it.copy(feedbackMessage = null) }
    }

    fun login(email: String, password: String) {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || password.isEmpty()) {
            _state.update { it.copy(loginError = UiText.Resource(R.string.login_enter_credentials)) }
            return
        }
        val region = _state.value.selectedRegion
        _state.update { it.copy(isLoggingIn = true, loginError = null) }
        viewModelScope.launch {
            try {
                val session = cloud.login(region, trimmedEmail, password)
                store.saveSession(session)
                _state.update {
                    it.copy(
                        session = session,
                        lastEmail = trimmedEmail,
                        isLoggingIn = false,
                        loginError = null
                    )
                }
                refreshDevices()
            } catch (e: YiCloudException) {
                _state.update {
                    it.copy(isLoggingIn = false, loginError = e.toUiText())
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isLoggingIn = false,
                        loginError = e.message?.takeIf { m -> m.isNotBlank() }?.let { UiText.Dynamic(it) }
                            ?: UiText.Resource(R.string.login_auth_error)
                    )
                }
            }
        }
    }

    fun refreshDevices() {
        val session = _state.value.session ?: return
        _state.update { it.copy(isLoadingDevices = true, devicesError = null) }
        viewModelScope.launch {
            try {
                val fetched = cloud.fetchDevices(session).map { dev ->
                    if (dev.tnpServerString.isNotBlank()) {
                        store.saveTnpInitString(dev.tnpServerString)
                    }
                    if (dev.hasPincode && dev.viewPassword.isBlank()) {
                        val cachedPwd = store.getDevicePinPassword(dev.uid)
                        if (!cachedPwd.isNullOrBlank()) dev.copy(viewPassword = cachedPwd) else dev
                    } else {
                        dev
                    }
                }
                val incoming = runCatching { cloud.fetchIncomingShares(session) }.getOrDefault(emptyList())
                _state.update { st ->
                    val updatedActive = st.activeDevice?.let { active ->
                        fetched.firstOrNull { it.uid == active.uid }?.copy(
                            viewPassword = active.viewPassword.ifBlank {
                                fetched.firstOrNull { it.uid == active.uid }?.viewPassword.orEmpty()
                            },
                            reconnectNonce = active.reconnectNonce
                        )
                    }
                    st.copy(
                        devices = fetched,
                        incomingShares = incoming,
                        activeDevice = updatedActive ?: st.activeDevice,
                        isLoadingDevices = false,
                        devicesError = null
                    )
                }
            } catch (e: YiCloudException) {
                if (e.code == 20202) {
                    logout(UiText.Resource(R.string.err_session_expired))
                } else {
                    _state.update { it.copy(isLoadingDevices = false, devicesError = e.toUiText()) }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isLoadingDevices = false,
                        devicesError = e.message?.takeIf { m -> m.isNotBlank() }?.let { UiText.Dynamic(it) }
                            ?: UiText.Resource(R.string.cameras_load_failed)
                    )
                }
            }
        }
    }

    fun openDevice(device: YiDevice) {
        passwordRetryCountByUid[device.uid] = 0
        if (device.hasPincode && device.viewPassword.isBlank()) {
            _state.update { it.copy(pinPromptDevice = device, pinError = null) }
        } else {
            _state.update { it.copy(activeDevice = device, isRefreshingDevicePassword = false) }
        }
    }

    fun dismissPinDialog() {
        _state.update { it.copy(pinPromptDevice = null, pinError = null, isVerifyingPin = false) }
    }

    fun submitDevicePin(pin: String) {
        val session = _state.value.session ?: return
        val device = _state.value.pinPromptDevice ?: return
        if (pin.isBlank()) {
            _state.update { it.copy(pinError = UiText.Resource(R.string.camera_pin_empty)) }
            return
        }
        _state.update { it.copy(isVerifyingPin = true, pinError = null) }
        viewModelScope.launch {
            try {
                val decryptedPwd = cloud.fetchDevicePasswordWithPin(session, device.uid, pin.trim())
                if (decryptedPwd.isBlank()) {
                    _state.update {
                        it.copy(isVerifyingPin = false, pinError = UiText.Resource(R.string.camera_pin_invalid))
                    }
                    return@launch
                }
                store.saveDevicePinCode(device.uid, pin.trim())
                store.saveDevicePinPassword(device.uid, decryptedPwd)
                passwordRetryCountByUid[device.uid] = 0
                val updated = device.copy(
                    viewPassword = decryptedPwd,
                    reconnectNonce = device.reconnectNonce + 1
                )
                _state.update { st ->
                    st.copy(
                        devices = st.devices.map { if (it.uid == updated.uid) updated else it },
                        pinPromptDevice = null,
                        isVerifyingPin = false,
                        pinError = null,
                        activeDevice = updated
                    )
                }
            } catch (e: YiCloudException) {
                _state.update { it.copy(isVerifyingPin = false, pinError = e.toUiText()) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isVerifyingPin = false,
                        pinError = e.message?.takeIf { m -> m.isNotBlank() }?.let { UiText.Dynamic(it) }
                            ?: UiText.Resource(R.string.camera_pin_check_error)
                    )
                }
            }
        }
    }

    fun requestPinForActiveDevice() {
        val session = _state.value.session ?: return
        val dev = _state.value.activeDevice ?: return
        if (_state.value.isRefreshingDevicePassword) return

        val attempt = passwordRetryCountByUid[dev.uid] ?: 0
        if (attempt >= 3) {
            if (dev.hasPincode) {
                store.clearDevicePinCache(dev.uid)
                _state.update {
                    it.copy(
                        activeDevice = null,
                        isRefreshingDevicePassword = false,
                        pinPromptDevice = dev.copy(viewPassword = ""),
                        pinError = UiText.Resource(R.string.camera_pin_rejected)
                    )
                }
            }
            return
        }

        passwordRetryCountByUid[dev.uid] = attempt + 1
        _state.update { it.copy(isRefreshingDevicePassword = true) }

        viewModelScope.launch {
            try {
                if (attempt > 0) {
                    delay(1500L)
                }
                val savedPin = store.getDevicePinCode(dev.uid)
                val freshPassword = cloud.fetchDevicePasswordWithPin(session, dev.uid, savedPin)
                val curActive = _state.value.activeDevice
                if (curActive == null || curActive.uid != dev.uid) {
                    _state.update { it.copy(isRefreshingDevicePassword = false) }
                    return@launch
                }
                if (freshPassword.isBlank() || freshPassword == "000000000000000") {
                    if (dev.hasPincode) {
                        store.clearDevicePinCache(dev.uid)
                        _state.update {
                            it.copy(
                                activeDevice = null,
                                isRefreshingDevicePassword = false,
                                pinPromptDevice = dev.copy(viewPassword = ""),
                                pinError = UiText.Resource(R.string.camera_pin_rejected)
                            )
                        }
                    } else {
                        _state.update { it.copy(isRefreshingDevicePassword = false) }
                    }
                    return@launch
                }

                if (dev.hasPincode) {
                    store.saveDevicePinPassword(dev.uid, freshPassword)
                }
                val updated = curActive.copy(
                    viewPassword = freshPassword,
                    reconnectNonce = curActive.reconnectNonce + 1
                )
                _state.update { st ->
                    st.copy(
                        devices = st.devices.map { if (it.uid == updated.uid) updated else it },
                        activeDevice = updated,
                        isRefreshingDevicePassword = false
                    )
                }
            } catch (e: YiCloudException) {
                if (e.code == YiCloudClient.CODE_PIN_REQUIRED || e.code == 20200 || dev.hasPincode) {
                    store.clearDevicePinCache(dev.uid)
                    _state.update {
                        it.copy(
                            activeDevice = null,
                            isRefreshingDevicePassword = false,
                            pinPromptDevice = dev.copy(hasPincode = true, viewPassword = ""),
                            pinError = UiText.Resource(R.string.camera_pin_rejected)
                        )
                    }
                } else {
                    _state.update { it.copy(isRefreshingDevicePassword = false) }
                }
            } catch (_: Exception) {
                _state.update { it.copy(isRefreshingDevicePassword = false) }
            }
        }
    }

    // --- Pairing & Switch Wi-Fi ---

    fun openAddCamera() {
        _state.update { it.copy(pairingTarget = PairingTarget.NewCamera, manageDialog = null) }
    }

    fun openSwitchWifi(device: YiDevice) {
        _state.update {
            it.copy(
                activeDevice = null,
                pairingTarget = PairingTarget.SwitchWifi(device),
                manageDialog = null
            )
        }
    }

    fun closePairing(refreshAfter: Boolean = false) {
        _state.update { it.copy(pairingTarget = null) }
        if (refreshAfter) {
            refreshDevices()
        }
    }

    suspend fun requestBindKey(): Result<String> {
        val session = _state.value.session
            ?: return Result.failure(YiCloudException(20202, "Not signed in", R.string.err_session_expired))
        return runCatching { cloud.getBindKey(session) }
    }

    suspend fun pollBindKey(bindKey: String): Result<BindCheckResult> {
        val session = _state.value.session
            ?: return Result.failure(YiCloudException(20202, "Not signed in", R.string.err_session_expired))
        return runCatching { cloud.checkBindKey(session, bindKey) }
    }

    suspend fun finishPairingRename(uid: String, cameraName: String): Result<Unit> {
        val session = _state.value.session
            ?: return Result.failure(YiCloudException(20202, "Not signed in", R.string.err_session_expired))
        val trimmed = cameraName.trim()
        val res = if (trimmed.isNotEmpty() && uid.isNotBlank()) {
            runCatching { cloud.renameDevice(session, uid, trimmed) }
        } else {
            Result.success(Unit)
        }
        _state.update {
            it.copy(
                pairingTarget = null,
                feedbackMessage = UiText.Resource(R.string.pairing_added_toast)
            )
        }
        refreshDevices()
        return res
    }

    // --- Account-level Camera Management ---

    fun openRenameDialog(device: YiDevice) {
        _state.update { it.copy(manageDialog = ManageDialogState.Rename(device), manageError = null) }
    }

    fun openManagePinDialog(device: YiDevice) {
        _state.update { it.copy(manageDialog = ManageDialogState.ManagePin(device), manageError = null) }
    }

    fun openUnbindDialog(device: YiDevice) {
        _state.update { it.copy(manageDialog = ManageDialogState.Unbind(device), manageError = null) }
    }

    fun openShareDialog(device: YiDevice) {
        _state.update {
            it.copy(
                manageDialog = ManageDialogState.Share(device),
                manageError = null,
                shareQrPayload = null,
                outgoingShares = emptyList()
            )
        }
        loadOutgoingShares(device.uid)
    }

    fun openIncomingSharesDialog() {
        _state.update { it.copy(manageDialog = ManageDialogState.IncomingShares, manageError = null) }
        refreshIncomingShares()
    }

    fun dismissManageDialog() {
        if (_state.value.isManageBusy) return
        _state.update {
            it.copy(
                manageDialog = null,
                manageError = null,
                shareQrPayload = null
            )
        }
    }

    fun renameDevice(device: YiDevice, newName: String) {
        val session = _state.value.session ?: return
        val trimmed = newName.trim()
        if (trimmed.isBlank()) {
            _state.update { it.copy(manageError = UiText.Resource(R.string.manage_rename_empty)) }
            return
        }
        _state.update { it.copy(isManageBusy = true, manageError = null) }
        viewModelScope.launch {
            try {
                cloud.renameDevice(session, device.uid, trimmed)
                _state.update { st ->
                    st.copy(
                        devices = st.devices.map { if (it.uid == device.uid) it.copy(name = trimmed) else it },
                        activeDevice = st.activeDevice?.let {
                            if (it.uid == device.uid) it.copy(name = trimmed) else it
                        },
                        manageDialog = null,
                        isManageBusy = false,
                        manageError = null,
                        feedbackMessage = UiText.Resource(R.string.manage_rename_success)
                    )
                }
            } catch (e: YiCloudException) {
                _state.update { it.copy(isManageBusy = false, manageError = e.toUiText()) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isManageBusy = false,
                        manageError = e.message?.takeIf { m -> m.isNotBlank() }?.let { UiText.Dynamic(it) }
                            ?: UiText.Resource(R.string.manage_action_failed)
                    )
                }
            }
        }
    }

    fun updateDevicePin(device: YiDevice, oldPin: String, newPin: String) {
        val session = _state.value.session ?: return
        _state.update { it.copy(isManageBusy = true, manageError = null) }
        viewModelScope.launch {
            try {
                val trimmedOld = oldPin.trim()
                val trimmedNew = newPin.trim()
                cloud.updateDevicePin(session, device.uid, trimmedOld, trimmedNew)
                val nowHasPin = trimmedNew.isNotEmpty()
                if (nowHasPin) {
                    store.saveDevicePinCode(device.uid, trimmedNew)
                    runCatching { cloud.fetchDevicePasswordWithPin(session, device.uid, trimmedNew) }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { store.saveDevicePinPassword(device.uid, it) }
                } else {
                    store.clearDevicePinCache(device.uid)
                }
                _state.update { st ->
                    st.copy(
                        devices = st.devices.map {
                            if (it.uid == device.uid) it.copy(hasPincode = nowHasPin) else it
                        },
                        activeDevice = st.activeDevice?.let {
                            if (it.uid == device.uid) it.copy(hasPincode = nowHasPin) else it
                        },
                        manageDialog = null,
                        isManageBusy = false,
                        manageError = null,
                        feedbackMessage = UiText.Resource(
                            if (nowHasPin) R.string.manage_pin_saved else R.string.manage_pin_removed
                        )
                    )
                }
            } catch (e: YiCloudException) {
                _state.update { it.copy(isManageBusy = false, manageError = e.toUiText()) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isManageBusy = false,
                        manageError = e.message?.takeIf { m -> m.isNotBlank() }?.let { UiText.Dynamic(it) }
                            ?: UiText.Resource(R.string.manage_action_failed)
                    )
                }
            }
        }
    }

    fun unbindDevice(device: YiDevice) {
        val session = _state.value.session ?: return
        _state.update { it.copy(isManageBusy = true, manageError = null) }
        viewModelScope.launch {
            try {
                cloud.unbindDevice(session, device.uid)
                store.clearDevicePinCache(device.uid)
                _state.update { st ->
                    st.copy(
                        devices = st.devices.filterNot { it.uid == device.uid },
                        activeDevice = if (st.activeDevice?.uid == device.uid) null else st.activeDevice,
                        manageDialog = null,
                        isManageBusy = false,
                        manageError = null,
                        feedbackMessage = UiText.Resource(R.string.manage_unbind_success)
                    )
                }
            } catch (e: YiCloudException) {
                _state.update { it.copy(isManageBusy = false, manageError = e.toUiText()) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isManageBusy = false,
                        manageError = e.message?.takeIf { m -> m.isNotBlank() }?.let { UiText.Dynamic(it) }
                            ?: UiText.Resource(R.string.manage_action_failed)
                    )
                }
            }
        }
    }

    // --- Camera Sharing ---

    fun loadOutgoingShares(uid: String) {
        val session = _state.value.session ?: return
        _state.update { it.copy(isLoadingShares = true, manageError = null) }
        viewModelScope.launch {
            try {
                val shares = cloud.fetchOutgoingShares(session, uid)
                _state.update { it.copy(outgoingShares = shares, isLoadingShares = false) }
            } catch (e: YiCloudException) {
                _state.update { it.copy(isLoadingShares = false, manageError = e.toUiText()) }
            } catch (_: Exception) {
                _state.update { it.copy(isLoadingShares = false) }
            }
        }
    }

    fun inviteShareByEmail(uid: String, email: String, shareRight: Int) {
        val session = _state.value.session ?: return
        if (email.trim().isBlank() || !email.contains("@")) {
            _state.update { it.copy(manageError = UiText.Resource(R.string.err_invalid_email)) }
            return
        }
        _state.update { it.copy(isManageBusy = true, manageError = null) }
        viewModelScope.launch {
            try {
                cloud.inviteShareByEmail(session, uid, email, shareRight)
                val updated = runCatching { cloud.fetchOutgoingShares(session, uid) }.getOrDefault(emptyList())
                _state.update {
                    it.copy(
                        outgoingShares = updated,
                        isManageBusy = false,
                        manageError = null,
                        feedbackMessage = UiText.Resource(R.string.share_invite_sent)
                    )
                }
            } catch (e: YiCloudException) {
                _state.update { it.copy(isManageBusy = false, manageError = e.toUiText()) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isManageBusy = false,
                        manageError = e.message?.takeIf { m -> m.isNotBlank() }?.let { UiText.Dynamic(it) }
                            ?: UiText.Resource(R.string.manage_action_failed)
                    )
                }
            }
        }
    }

    fun generateShareQr(uid: String, shareRight: Int) {
        val session = _state.value.session ?: return
        _state.update { it.copy(isGeneratingShareQr = true, manageError = null) }
        viewModelScope.launch {
            try {
                val qrPayload = cloud.generateShareQrPayload(session, uid, shareRight)
                _state.update { it.copy(shareQrPayload = qrPayload, isGeneratingShareQr = false) }
            } catch (e: YiCloudException) {
                _state.update { it.copy(isGeneratingShareQr = false, manageError = e.toUiText()) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isGeneratingShareQr = false,
                        manageError = e.message?.takeIf { m -> m.isNotBlank() }?.let { UiText.Dynamic(it) }
                            ?: UiText.Resource(R.string.manage_action_failed)
                    )
                }
            }
        }
    }

    fun revokeShare(shareId: Int, uid: String) {
        val session = _state.value.session ?: return
        _state.update { it.copy(isManageBusy = true, manageError = null) }
        viewModelScope.launch {
            try {
                cloud.revokeShare(session, shareId, uid)
                _state.update { st ->
                    st.copy(
                        outgoingShares = st.outgoingShares.filterNot { it.shareId == shareId },
                        isManageBusy = false,
                        feedbackMessage = UiText.Resource(R.string.share_revoked)
                    )
                }
            } catch (e: YiCloudException) {
                _state.update { it.copy(isManageBusy = false, manageError = e.toUiText()) }
            } catch (_: Exception) {
                _state.update { it.copy(isManageBusy = false, manageError = UiText.Resource(R.string.manage_action_failed)) }
            }
        }
    }

    fun refreshIncomingShares() {
        val session = _state.value.session ?: return
        _state.update { it.copy(isLoadingShares = true, manageError = null) }
        viewModelScope.launch {
            val list = runCatching { cloud.fetchIncomingShares(session) }.getOrDefault(emptyList())
            _state.update { it.copy(incomingShares = list, isLoadingShares = false) }
        }
    }

    fun respondIncomingShare(shareId: Int, accept: Boolean) {
        val session = _state.value.session ?: return
        _state.update { it.copy(isManageBusy = true, manageError = null) }
        viewModelScope.launch {
            try {
                cloud.respondIncomingShare(session, shareId, accept)
                _state.update { st ->
                    st.copy(
                        incomingShares = st.incomingShares.filterNot { it.shareId == shareId },
                        isManageBusy = false,
                        feedbackMessage = UiText.Resource(
                            if (accept) R.string.share_accepted else R.string.share_declined
                        )
                    )
                }
                if (accept) refreshDevices()
            } catch (e: YiCloudException) {
                _state.update { it.copy(isManageBusy = false, manageError = e.toUiText()) }
            } catch (_: Exception) {
                _state.update { it.copy(isManageBusy = false, manageError = UiText.Resource(R.string.manage_action_failed)) }
            }
        }
    }

    // --- Cloud Alerts ---

    suspend fun fetchCloudAlertsForDevice(uid: String, daysBack: Int = 7): List<CameraAlertEvent> {
        val session = _state.value.session ?: return emptyList()
        return runCatching { cloud.fetchDeviceAlerts(session, uid, daysBack = daysBack, limit = 60) }
            .getOrDefault(emptyList())
    }

    fun closePlayer() {
        _state.value.activeDevice?.uid?.let { passwordRetryCountByUid.remove(it) }
        _state.update { it.copy(activeDevice = null, isRefreshingDevicePassword = false) }
    }

    fun logout(message: UiText? = null) {
        val cur = _state.value
        store.clearSession()
        store.saveLastEmail(cur.session?.email ?: cur.lastEmail, cur.selectedRegion)
        _state.update {
            it.copy(
                session = null,
                devices = emptyList(),
                activeDevice = null,
                pinPromptDevice = null,
                pairingTarget = null,
                manageDialog = null,
                outgoingShares = emptyList(),
                incomingShares = emptyList(),
                devicesError = null,
                loginError = message
            )
        }
    }

    private fun YiCloudException.toUiText(): UiText =
        if (messageResId != null) UiText.Resource(messageResId, messageArgs) else UiText.Dynamic(message)
}
