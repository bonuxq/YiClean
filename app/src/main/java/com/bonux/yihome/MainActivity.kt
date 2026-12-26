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
import com.bonux.yihome.ui.AppLocaleHelper
import com.bonux.yihome.ui.AppViewModel
import com.bonux.yihome.ui.CameraListScreen
import com.bonux.yihome.ui.CameraPlayerScreen
import com.bonux.yihome.ui.LanguagePickerDialog
import com.bonux.yihome.ui.LoginScreen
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

                    activeDevice != null -> CameraPlayerScreen(
                        device = activeDevice,
                        isRefreshingPassword = state.isRefreshingDevicePassword,
                        onBack = viewModel::closePlayer,
                        onPasswordInvalid = viewModel::requestPinForActiveDevice
                    )

                    else -> CameraListScreen(
                        session = session,
                        devices = state.devices,
                        isLoading = state.isLoadingDevices,
                        errorMessage = state.devicesError?.asString(),
                        pinPromptDevice = state.pinPromptDevice,
                        pinError = state.pinError?.asString(),
                        isVerifyingPin = state.isVerifyingPin,
                        onRefresh = viewModel::refreshDevices,
                        onOpenLanguage = { showLanguageDialog = true },
                        onOpenDevice = viewModel::openDevice,
                        onDismissPin = viewModel::dismissPinDialog,
                        onSubmitPin = viewModel::submitDevicePin,
                        onLogout = { viewModel.logout() }
                    )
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
