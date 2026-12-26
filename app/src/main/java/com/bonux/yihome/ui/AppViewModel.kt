package com.bonux.yihome.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bonux.yihome.R
import com.bonux.yihome.YiCleanApp
import com.bonux.yihome.cloud.YiCloudException
import com.bonux.yihome.cloud.YiDevice
import com.bonux.yihome.cloud.YiRegion
import com.bonux.yihome.cloud.YiSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    val pinPromptDevice: YiDevice? = null,
    val pinError: UiText? = null,
    val isVerifyingPin: Boolean = false
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as YiCleanApp
    private val store = app.sessionStore
    private val cloud = app.cloudClient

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
                _state.update {
                    it.copy(
                        devices = fetched,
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
        if (device.hasPincode && device.viewPassword.isBlank()) {
            _state.update { it.copy(pinPromptDevice = device, pinError = null) }
        } else {
            _state.update { it.copy(activeDevice = device) }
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
                store.saveDevicePinPassword(device.uid, decryptedPwd)
                val updated = device.copy(viewPassword = decryptedPwd)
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
        val dev = _state.value.activeDevice ?: return
        _state.update {
            it.copy(
                activeDevice = null,
                pinPromptDevice = dev.copy(viewPassword = ""),
                pinError = UiText.Resource(R.string.camera_pin_rejected)
            )
        }
    }

    fun closePlayer() {
        _state.update { it.copy(activeDevice = null) }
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
                devicesError = null,
                loginError = message
            )
        }
    }

    private fun YiCloudException.toUiText(): UiText =
        if (messageResId != null) UiText.Resource(messageResId, messageArgs) else UiText.Dynamic(message)
}
