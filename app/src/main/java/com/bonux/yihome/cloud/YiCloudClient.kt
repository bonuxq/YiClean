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
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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

        val json = executeRequest(region, "/v4/users/login", HttpMethod.GET, params)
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
        val json = executeSigned(session, "/v5/devices/list", HttpMethod.GET, params)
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
        val json = executeSigned(session, "/v4/tnp/device_info", HttpMethod.GET, params)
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
        val json = executeSigned(session, "/v5/devices/password", HttpMethod.GET, params)
        parseDevicePasswordResponse(uid, json)
    }

    // --- QR Code Camera Pairing ---

    suspend fun getBindKey(session: YiSession): String = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["userid"] = session.userId
        params["timestamp"] = YiCrypto.utcShiftedTimestampMs().toString()
        val json = executeSigned(session, "/v2/qrcode/get_bindkey", HttpMethod.GET, params)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }
        val data = json.optJSONObject("data")
        val bindKey = data?.optString("bindkey", "").orEmpty()
        if (bindKey.isBlank()) {
            throw YiCloudException(-1, "Empty bindkey from Yi server", R.string.err_server_empty)
        }
        bindKey
    }

    suspend fun checkBindKey(session: YiSession, bindKey: String): BindCheckResult = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["bindkey"] = bindKey
        params["timestamp"] = YiCrypto.utcShiftedTimestampMs().toString()
        val json = executeSigned(session, "/v2/qrcode/check_bindkey", HttpMethod.GET, params)
        parseBindCheckResponse(json)
    }

    // --- Account-level Camera Management ---

    suspend fun renameDevice(session: YiSession, uid: String, newName: String) = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["userid"] = session.userId
        params["token"] = session.token
        params["uid"] = uid
        params["name"] = newName.trim()
        params["message"] = ""
        val json = executeSigned(session, "/v2/devices/edit", HttpMethod.GET, params)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }
    }

    suspend fun unbindDevice(session: YiSession, uid: String) = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["userid"] = session.userId
        params["token"] = session.token
        params["uid"] = uid
        val json = executeSigned(session, "/v2/devices/del", HttpMethod.GET, params)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }
    }

    suspend fun updateDevicePin(
        session: YiSession,
        uid: String,
        oldPin: String,
        newPin: String
    ) = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["userid"] = session.userId
        params["uid"] = uid
        params["new_pincode"] = YiCrypto.hashDevicePin(newPin.trim(), uid)
        params["old_pincode"] = YiCrypto.hashDevicePin(oldPin.trim(), uid)
        val json = executeSigned(session, "/v4/devices/pincode", HttpMethod.PUT, params)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }
    }

    // --- Cloud Alerts ---

    suspend fun fetchDeviceAlerts(
        session: YiSession,
        uid: String,
        daysBack: Int = 7,
        limit: Int = 60
    ): List<CameraAlertEvent> = withContext(Dispatchers.IO) {
        val toSec = System.currentTimeMillis() / 1000L
        val fromSec = toSec - daysBack.coerceIn(1, 30) * 86_400L
        val params = LinkedHashMap<String, String>()
        params["seq"] = "0"
        params["userid"] = session.userId
        params["type"] = ""
        params["sub_type"] = ""
        params["from"] = fromSec.toString()
        params["to"] = toSec.toString()
        params["limit"] = limit.coerceIn(1, 200).toString()
        params["fromDB"] = "false"
        params["expires"] = "300"
        val json = executeSigned(session, "/v2/alert/list", HttpMethod.GET, params)
        parseAlertListResponse(json, filterUid = uid)
    }

    // --- Camera Sharing (/v8/usershare) ---

    suspend fun fetchOutgoingShares(session: YiSession, uid: String? = null): List<ShareRecord> =
        withContext(Dispatchers.IO) {
            val params = LinkedHashMap<String, String>()
            params["seq"] = "1"
            params["timestamp"] = System.currentTimeMillis().toString()
            params["userid"] = session.userId
            val json = executeSigned(session, "/v8/usershare/invite", HttpMethod.GET, params)
            parseShareListResponse(json, filterUid = uid, isIncoming = false)
        }

    suspend fun fetchIncomingShares(session: YiSession): List<ShareRecord> = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["timestamp"] = System.currentTimeMillis().toString()
        params["userid"] = session.userId
        val json = executeSigned(session, "/v8/usershare/invitee/list", HttpMethod.GET, params)
        parseShareListResponse(json, filterUid = null, isIncoming = true)
    }

    suspend fun inviteShareByEmail(
        session: YiSession,
        uid: String,
        email: String,
        shareRight: Int = SHARE_RIGHT_LIVE_AND_ACTIVITY
    ) = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis().toString()
        val signParams = LinkedHashMap<String, String>()
        signParams["dynamicLink"] = ""
        signParams["seq"] = "1"
        signParams["shareRight"] = shareRight.toString()
        signParams["shareToEmail"] = email.trim()
        signParams["shareType"] = "3"
        signParams["timestamp"] = ts
        signParams["uids"] = uid
        signParams["userid"] = session.userId
        val hmac = YiCrypto.signQueryParams(signParams, session.token, session.tokenSecret)

        val bodyJson = JSONObject().apply {
            put("dynamicLink", "")
            put("seq", 1)
            put("shareRight", shareRight.toString())
            put("shareToEmail", email.trim())
            put("shareType", "3")
            put("timestamp", ts)
            put("uids", uid)
            put("userid", session.userId)
            put("hmac", hmac)
        }
        val json = executePostJson(session.region, "/v8/usershare/invite", bodyJson)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }
    }

    suspend fun generateShareQrPayload(
        session: YiSession,
        uid: String,
        shareRight: Int = SHARE_RIGHT_LIVE_AND_ACTIVITY
    ): String = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis()
        val signParams = LinkedHashMap<String, String>()
        signParams["seq"] = "1"
        signParams["shareRight"] = shareRight.toString()
        signParams["timestamp"] = ts.toString()
        signParams["uids"] = uid
        signParams["userid"] = session.userId
        val hmac = YiCrypto.signQueryParams(signParams, session.token, session.tokenSecret)

        val bodyJson = JSONObject().apply {
            put("seq", 1)
            put("shareRight", shareRight)
            put("timestamp", ts)
            put("uids", uid)
            put("userid", session.userId)
            put("hmac", hmac)
        }
        val json = executePostJson(session.region, "/v8/usershare/qrcode/invite", bodyJson)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }
        val token = json.optJSONObject("data")?.optString("token", "").orEmpty()
        val parts = token.split(",")
        if (parts.size < 2 || parts[1].isBlank()) {
            throw YiCloudException(-1, "Empty share token", R.string.err_server_empty)
        }
        val qrObj = JSONObject().apply {
            put("shareId", parts[1])
            put("userId", session.userId)
        }
        "USER_SHARE_QRCODE$qrObj"
    }

    suspend fun revokeShare(session: YiSession, shareId: Int, uid: String) = withContext(Dispatchers.IO) {
        val params = LinkedHashMap<String, String>()
        params["seq"] = "1"
        params["shareId"] = shareId.toString()
        params["timestamp"] = System.currentTimeMillis().toString()
        params["uids"] = uid
        params["userid"] = session.userId
        val json = executeSigned(session, "/v8/usershare/invite", HttpMethod.DELETE, params)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }
    }

    suspend fun respondIncomingShare(
        session: YiSession,
        shareId: Int,
        accept: Boolean
    ) = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis().toString()
        val actionType = if (accept) "1" else "2"
        val signParams = LinkedHashMap<String, String>()
        signParams["seq"] = "1"
        signParams["shareId"] = shareId.toString()
        signParams["timestamp"] = ts
        signParams["type"] = actionType
        signParams["userid"] = session.userId
        val hmac = YiCrypto.signQueryParams(signParams, session.token, session.tokenSecret)

        val bodyJson = JSONObject().apply {
            put("seq", 1)
            put("shareId", shareId.toString())
            put("timestamp", ts)
            put("type", actionType)
            put("userid", session.userId)
            put("hmac", hmac)
        }
        val json = executePostJson(session.region, "/v8/usershare/invitee/action", bodyJson)
        val code = json.optInt("code", -1)
        if (code != 20000) {
            throw cloudError(code, json.optString("msg"))
        }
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

    private enum class HttpMethod { GET, PUT, DELETE }

    private fun executeSigned(
        session: YiSession,
        path: String,
        method: HttpMethod,
        params: LinkedHashMap<String, String>
    ): JSONObject {
        val hmac = YiCrypto.signQueryParams(params, session.token, session.tokenSecret)
        val withHmac = LinkedHashMap(params)
        withHmac["hmac"] = hmac
        return executeRequest(session.region, path, method, withHmac)
    }

    private fun executeRequest(
        region: YiRegion,
        path: String,
        method: HttpMethod,
        params: LinkedHashMap<String, String>
    ): JSONObject {
        val rawQuery = params.entries.joinToString("&") { "${it.key}=${it.value}" }
        val httpUrl = (region.baseUrl + path).toHttpUrl()
            .newBuilder()
            .query(rawQuery)
            .build()

        val builder = Request.Builder()
            .url(httpUrl)
            .addHeader("x-kamihome-appType", "ANDROID")
            .addHeader("x-kamihome-packageType", "RELEASE")
            .addHeader("x-xiaoyi-appCountryCode", region.countryCode)
            .addHeader("x-xiaoyi-appVersion", "7.0.5")
            .addHeader("User-Agent", "YiHome/7.0.5 (Android ${Build.VERSION.RELEASE}; ${Build.MODEL})")

        when (method) {
            HttpMethod.GET -> builder.get()
            HttpMethod.PUT -> builder.put(FormBody.Builder().build())
            HttpMethod.DELETE -> builder.delete()
        }

        return executeCall(builder.build())
    }

    private fun executePostJson(
        region: YiRegion,
        path: String,
        bodyJson: JSONObject
    ): JSONObject {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val request = Request.Builder()
            .url(region.baseUrl + path)
            .post(bodyJson.toString().toRequestBody(mediaType))
            .addHeader("x-kamihome-appType", "ANDROID")
            .addHeader("x-kamihome-packageType", "RELEASE")
            .addHeader("x-xiaoyi-appCountryCode", region.countryCode)
            .addHeader("x-xiaoyi-appVersion", "7.0.5")
            .addHeader("User-Agent", "YiHome/7.0.5 (Android ${Build.VERSION.RELEASE}; ${Build.MODEL})")
            .build()
        return executeCall(request)
    }

    private fun executeCall(request: Request): JSONObject {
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
        const val SHARE_RIGHT_LIVE_ONLY = 1
        const val SHARE_RIGHT_LIVE_AND_ACTIVITY = 7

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

        fun parseBindCheckResponse(json: JSONObject): BindCheckResult {
            val code = json.optInt("code", -1)
            if (code != 20000) {
                throw cloudError(code, json.optString("msg"))
            }
            val data = json.optJSONObject("data")
                ?: return BindCheckResult(BindCheckState.WAITING, ret = 0, checkAfterSec = 3)
            val ret = data.optInt("ret", 0)
            val checkAfter = data.optInt("check_after", 3).let { if (it in 1..20) it else 3 }
            val uid = data.optString("uid", "")
            val state = when (ret) {
                1 -> BindCheckState.SUCCESS
                0 -> BindCheckState.WAITING
                -5 -> BindCheckState.ALREADY_BOUND_OR_WRONG_REGION
                -3 -> BindCheckState.EXPIRED
                -2 -> BindCheckState.NOT_FOUND
                else -> BindCheckState.SERVER_ERROR
            }
            return BindCheckResult(state = state, ret = ret, checkAfterSec = checkAfter, uid = uid)
        }

        fun parseAlertListResponse(json: JSONObject, filterUid: String? = null): List<CameraAlertEvent> {
            val code = json.optInt("code", -1)
            if (code != 20000) return emptyList()
            val arr = json.optJSONArray("data")
                ?: json.optJSONObject("data")?.optJSONArray("alerts")
                ?: return emptyList()
            val out = ArrayList<CameraAlertEvent>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val uid = obj.optString("uid", "")
                if (!filterUid.isNullOrBlank() && uid.isNotBlank() && uid != filterUid) continue
                val rawTime = obj.optLong("time", 0L)
                if (rawTime <= 0L) continue
                val tsMs = if (rawTime < 10_000_000_000L) rawTime * 1000L else rawTime
                val typeInt = obj.optInt("type", 0)
                val subTypeInt = obj.optInt("sub_type", 0)
                val id = obj.optString("id", "").ifBlank { "${uid}_$tsMs" }
                val desc = obj.optString("event_desc", "").ifBlank { obj.optString("content", "") }
                out.add(
                    CameraAlertEvent(
                        id = id,
                        uid = uid.ifBlank { filterUid.orEmpty() },
                        timestampMs = tsMs,
                        durationSec = obj.optInt("play_time", 0),
                        type = mapCloudAlertType(typeInt, subTypeInt),
                        rawType = if (subTypeInt != 0) subTypeInt else typeInt,
                        description = desc,
                        fromP2p = false
                    )
                )
            }
            return out.sortedByDescending { it.timestampMs }
        }

        fun mapCloudAlertType(type: Int, subType: Int): CameraAlertType {
            val code = if (subType != 0) subType else type
            return when (code) {
                2, 4, 21, 22 -> CameraAlertType.HUMAN
                3, 5, 6 -> CameraAlertType.BABY_CRYING
                7, 8, 12, 13 -> CameraAlertType.ABNORMAL_SOUND
                14, 15 -> CameraAlertType.FACE
                16, 17 -> CameraAlertType.VEHICLE
                18, 19 -> CameraAlertType.PET
                0, 1, 9, 10, 11 -> CameraAlertType.MOTION
                else -> CameraAlertType.OTHER
            }
        }

        fun parseShareListResponse(
            json: JSONObject,
            filterUid: String? = null,
            isIncoming: Boolean = false
        ): List<ShareRecord> {
            val code = json.optInt("code", -1)
            if (code != 20000) return emptyList()
            val arr = json.optJSONArray("data") ?: return emptyList()
            val out = mutableListOf<ShareRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val shareId = obj.optInt("shareId", -1)
                if (shareId < 0) continue
                val state = obj.optInt("sharedState", 1)
                // Skip cancelled (3), rejected (4), expired (5)
                if (state in 3..5) continue
                val email = if (isIncoming) {
                    obj.optString("shareBy", "").ifBlank { obj.optString("sharedToName", "") }
                } else {
                    obj.optString("sharedToEmail", "").ifBlank {
                        obj.optString("sharedToName", "").ifBlank { obj.optString("shareToMobile", "") }
                    }
                }
                val devicesArr = obj.optJSONArray("shareDevices")
                if (devicesArr != null && devicesArr.length() > 0) {
                    for (j in 0 until devicesArr.length()) {
                        val dev = devicesArr.optJSONObject(j) ?: continue
                        val uid = dev.optString("uid", "")
                        if (!filterUid.isNullOrBlank() && uid != filterUid) continue
                        out.add(
                            ShareRecord(
                                shareId = shareId,
                                uid = uid,
                                email = email,
                                shareRight = dev.optInt("shareRight", SHARE_RIGHT_LIVE_ONLY),
                                status = state,
                                isIncoming = isIncoming
                            )
                        )
                    }
                } else if (filterUid.isNullOrBlank()) {
                    out.add(
                        ShareRecord(
                            shareId = shareId,
                            uid = "",
                            email = email,
                            shareRight = SHARE_RIGHT_LIVE_ONLY,
                            status = state,
                            isIncoming = isIncoming
                        )
                    )
                }
            }
            return out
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
            41402 -> R.string.err_share_max_limit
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
                41402 -> "Maximum number of shared users reached"
                -10003 -> "Temporary Yi service error — please try again"
                else -> cleanMsg ?: "Sign-in failed (code $code)"
            }
        }
    }
}
