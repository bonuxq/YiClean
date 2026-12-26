package com.bonux.yihome.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bonux.yihome.R
import com.bonux.yihome.YiCleanApp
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
    val isVerifyingPin: Boolean = false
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
                devicesError = null,
                loginError = message
            )
        }
    }

    private fun YiCloudException.toUiText(): UiText =
        if (messageResId != null) UiText.Resource(messageResId, messageArgs) else UiText.Dynamic(message)
}
