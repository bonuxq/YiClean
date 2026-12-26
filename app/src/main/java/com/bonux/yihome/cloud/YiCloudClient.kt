package com.bonux.yihome.cloud

import android.os.Build
import androidx.annotation.StringRes
import com.bonux.yihome.R
import com.bonux.yihome.p2p.NativeLibLoader
import com.p2p.pppp_api.PPPP_APIs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class YiCloudClient {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun login(region: YiRegion, email: String, password: String): YiSession = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        if (region.isChina) {
            params["email"] = email.trim()
        } else {
            params["account"] = email.trim()
        }
        params["password"] = YiCrypto.hashLoginPassword(password)
        params["dev_name"] = Build.BRAND.ifBlank { "Android" }
        params["dev_type"] = Build.MODEL.ifBlank { "Phone" }
        params["dev_os_version"] = "Android ${Build.VERSION.RELEASE}"

        val json = executeGet(region, "/v4/users/login", params)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }
        val data = json.optJSONObject("data")
            ?: throw YiCloudException(-1, "Empty auth data", R.string.err_empty_auth_data)

        val userId = data.optString("userid")
        val token = data.optString("token")
        val tokenSecret = data.optString("token_secret")
        if (userId.isBlank() || token.isBlank() || tokenSecret.isBlank()) {
            throw YiCloudException(-1, "Incomplete session data", R.string.err_incomplete_session)
        }

        YiSession(
            region = region,
            email = email.trim(),
            userId = userId,
            token = token,
            tokenSecret = tokenSecret,
            displayName = data.optString("name", email.trim())
        )
    }

    suspend fun fetchDevices(session: YiSession): List<YiDevice> = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["userid"] = session.userId
        val hmac = YiCrypto.signQueryParams(params, session.token, session.tokenSecret)

        val requestParams = LinkedHashMap(params)
        requestParams["hmac"] = hmac

        val json = executeGet(session.region, "/v5/devices/list", requestParams)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }

        val dataArray = json.optJSONArray("data") ?: JSONArray()
        val parsedDevices = mutableListOf<YiDevice>()
        for (i in 0 until dataArray.length()) {
            val obj = dataArray.optJSONObject(i) ?: continue
            parsedDevices.add(parseDevice(obj, isChina = session.region.isChina))
        }

        // Step 1: Fetch TNP P2P routing info in parallel
        val withTnp = parsedDevices.map { device ->
            async {
                val tnp = runCatching { fetchTnpDeviceInfo(session, device.uid) }.getOrNull()
                if (tnp != null && tnp.did.isNotBlank()) {
                    val detected = P2pTransportType.detect(tnp.did)
                    device.copy(
                        p2pId = tnp.did,
                        transportType = detected,
                        tnpServerString = tnp.initString,
                        tnpLicenseKey = tnp.licenseRaw
                    )
                } else {
                    device
                }
            }
        }.awaitAll()

        // Step 2: Check real-time online/offline status via PPPP_CheckDevOnline (same as official DevicesManager)
        val firstInitStr = withTnp.firstOrNull { it.tnpServerString.isNotBlank() }?.tnpServerString
        if (!firstInitStr.isNullOrBlank()) {
            runCatching { NativeLibLoader.ensureTnpInitialized(firstInitStr) }
        }

        withTnp.map { device ->
            async {
                if (device.transportType == P2pTransportType.TNP && device.tnpServerString.isNotBlank()) {
                    probeTnpOnlineStatus(device)
                } else {
                    device
                }
            }
        }.awaitAll()
    }

    private fun probeTnpOnlineStatus(device: YiDevice): YiDevice {
        return try {
            val lastLogin = IntArray(1)
            val ret = PPPP_APIs.PPPP_CheckDevOnline(device.p2pId, device.tnpServerString, 2, lastLogin)
            when (ret) {
                0 -> device.copy(
                    online = false,
                    lastOnlineTimeMs = if (lastLogin[0] > 0) lastLogin[0].toLong() * 1000L else device.lastOnlineTimeMs,
                    onlineVerifiedByP2p = true
                )
                1 -> device.copy(
                    online = true,
                    lastOnlineTimeMs = -1L,
                    onlineVerifiedByP2p = true
                )
                else -> device
            }
        } catch (_: Throwable) {
            device
        }
    }

    suspend fun fetchTnpDeviceInfo(session: YiSession, uid: String): TnpInfo? = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["userid"] = session.userId
        params["uid"] = uid
        val hmac = YiCrypto.signQueryParams(params, session.token, session.tokenSecret)

        val requestParams = LinkedHashMap(params)
        requestParams["hmac"] = hmac

        val json = executeGet(session.region, "/v4/tnp/device_info", requestParams)
        if (json.optInt("code", -1) != 20000) return@withContext null
        val data = json.optJSONObject("data") ?: return@withContext null
        val did = data.optString("DID", "")
        val initString = data.optString("InitString", "")
        val license = data.optString("License", "")
        if (did.isBlank()) null else TnpInfo(did, initString, license)
    }

    suspend fun fetchDevicePasswordWithPin(
        session: YiSession,
        uid: String,
        pinCode: String = ""
    ): String = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["userid"] = session.userId
        params["uid"] = uid
        params["pincode"] = YiCrypto.hashDevicePin(pinCode, uid)
        val hmac = YiCrypto.signQueryParams(params, session.token, session.tokenSecret)

        val requestParams = LinkedHashMap(params)
        requestParams["hmac"] = hmac

        val json = executeGet(session.region, "/v5/devices/password", requestParams)
        parseDevicePasswordResponse(uid, json)
    }

    private fun parseDevice(obj: JSONObject, isChina: Boolean): YiDevice {
        val uid = obj.optString("uid")
        val showDid = obj.optString("did", uid)
        val name = obj.optString("name").ifBlank { "Yi Camera ($showDid)" }
        val model = obj.optString("model", "")
        val firmware = obj.optString("interVersion", "")
        val cloudOnline = obj.optBoolean("online", false)
        val state = obj.optInt("state", 0)
        val isShared = obj.optBoolean("share", false)
        val hasPincode = obj.optBoolean("hasPincode", false)
        val rawPwd = obj.optString("password", "")
        val decryptedPwd = if (hasPincode) "" else YiCrypto.decryptDevicePassword(uid, rawPwd)
        val forceRelay = obj.optInt("relayFlag", 0) == 1

        var isMediaEncrypted = true
        var wakeup = false
        var localIp = ""
        var ssid = ""
        val ipcParamStr = obj.optString("ipcParam", "")
        if (ipcParamStr.isNotBlank()) {
            runCatching {
                val ipc = JSONObject(ipcParamStr)
                isMediaEncrypted = ipc.optBoolean("p2p_encrypt", true)
                wakeup = ipc.optBoolean("wakeup", false)
                localIp = ipc.optString("ip", "")
                ssid = ipc.optString("ssid", "")
            }
        }

        // Cloud state==0 means offline even if cached online flag is stale
        val initialOnline = cloudOnline && state != 0

        return YiDevice(
            uid = uid,
            showDid = showDid,
            name = name,
            model = model,
            firmwareVersion = firmware,
            online = initialOnline,
            state = state,
            isShared = isShared,
            hasPincode = hasPincode,
            viewPassword = decryptedPwd,
            isMediaEncrypted = isMediaEncrypted,
            forceRelay = forceRelay,
            wakeup = wakeup,
            localIp = localIp,
            ssid = ssid,
            isRegionUtcDefault = !isChina
        )
    }

    private fun executeGet(
        region: YiRegion,
        path: String,
        params: LinkedHashMap<String, String>
    ): JSONObject {
        val rawQuery = params.entries.joinToString("&") { "${it.key}=${it.value}" }
        val httpUrl = (region.baseUrl + path).toHttpUrl()
            .newBuilder()
            .query(rawQuery)
            .build()

        val request = Request.Builder()
            .url(httpUrl)
            .get()
            .addHeader("x-kamihome-appType", "ANDROID")
            .addHeader("x-kamihome-packageType", "RELEASE")
            .addHeader("x-xiaoyi-appCountryCode", region.countryCode)
            .addHeader("x-xiaoyi-appVersion", "7.0.5")
            .addHeader("User-Agent", "YiHome/7.0.5 (Android ${Build.VERSION.RELEASE}; ${Build.MODEL})")
            .build()

        try {
            httpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw YiCloudException(
                        resp.code,
                        "Yi server unavailable (HTTP ${resp.code})",
                        R.string.err_server_http_fmt,
                        listOf(resp.code)
                    )
                }
                if (body.isBlank()) {
                    throw YiCloudException(-1, "Empty response from Yi server", R.string.err_server_empty)
                }
                return JSONObject(body)
            }
        } catch (e: YiCloudException) {
            throw e
        } catch (_: UnknownHostException) {
            throw YiCloudException(-1, "No internet connection or Yi server unreachable", R.string.err_no_internet)
        } catch (_: SocketTimeoutException) {
            throw YiCloudException(-1, "Timed out waiting for Yi server", R.string.err_server_timeout)
        } catch (e: IOException) {
            val detail = e.localizedMessage ?: "network error"
            throw YiCloudException(-1, "Network error: $detail", R.string.err_network_fmt, listOf(detail))
        }
    }

    companion object {
        const val CODE_PIN_REQUIRED = 51125

        fun parseDevicePasswordResponse(uid: String, json: JSONObject): String {
            val code = json.optInt("code", -1)
            if (code != 20000) {
                throw cloudError(code, json.optString("msg"))
            }
            val dataObj = json.optJSONObject("data")
            val rawHex = if (dataObj != null) {
                dataObj.optString("password", "")
            } else {
                json.optString("data", "")
            }
            return YiCrypto.decryptDevicePassword(uid, rawHex)
        }

        @StringRes
        fun errorResIdForCode(code: Int): Int? = when (code) {
            20202 -> R.string.err_session_expired
            20251 -> R.string.err_invalid_email
            20252 -> R.string.err_account_already_bound
            20253 -> R.string.err_account_not_found
            20260, 20261, 20262 -> R.string.err_wrong_password
            20244, 20245 -> R.string.err_too_many_attempts
            20247 -> R.string.err_login_check_data
            20280, 20281, 20282 -> R.string.err_account_needs_verification
            20103, 20104, 20105, 20106 -> R.string.err_wrong_credentials_or_region
            20200, CODE_PIN_REQUIRED -> R.string.err_wrong_pin
            30301 -> R.string.err_wrong_region
            40110 -> R.string.err_account_not_activated
            40120, 40124 -> R.string.err_invalid_verify_code
            -10003 -> R.string.err_temp_service
            else -> null
        }

        fun cloudError(code: Int, serverMsg: String? = null): YiCloudException {
            val knownRes = errorResIdForCode(code)
            val fallback = explainErrorCode(code, serverMsg)
            return if (knownRes != null) {
                YiCloudException(code, fallback, knownRes)
            } else {
                val cleanMsg = serverMsg?.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() } }
                if (cleanMsg != null) {
                    YiCloudException(code, cleanMsg, null)
                } else {
                    YiCloudException(code, fallback, R.string.err_login_code_fmt, listOf(code))
                }
            }
        }

        fun explainErrorCode(code: Int, serverMsg: String? = null): String {
            val cleanMsg = serverMsg?.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() } }
            return when (code) {
                20202 -> "Session expired — please sign in again"
                20251 -> "Invalid email format"
                20252 -> "This account is already linked"
                20253 -> "Account not found — check your email and selected region"
                20260, 20261, 20262 -> "Incorrect password"
                20244, 20245 -> "Too many login attempts — please wait a few minutes"
                20247 -> "Sign-in error — check your account credentials"
                20280, 20281, 20282 -> "Account requires email verification or linking"
                20103, 20104, 20105, 20106 -> "Wrong email, password, or region"
                20200, CODE_PIN_REQUIRED -> "Wrong PIN or device password"
                30301 -> "Account is registered in another region — switch region above"
                40110 -> "Account not activated — confirm via the email link"
                40120, 40124 -> "Invalid or expired verification code"
                -10003 -> "Temporary Yi service error — please try again"
                else -> cleanMsg ?: "Sign-in failed (code $code)"
            }
        }
    }
}
