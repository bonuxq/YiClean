package com.bonux.yihome.cloud

import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.Calendar
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object YiCrypto {
    private const val LOGIN_PASSWORD_HMAC_KEY = "KXLiUdAsO81ycDyEJAeETC\$KklXdz3AC"
    private const val NONCE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private const val QR_WIFI_XOR_KEY = "89JFSjo8HUbhou5776NJOMp9i90ghg7Y78G78t68899y79HY7g7y87y9ED45Ew30O0jkkl"
    private val random = SecureRandom()

    fun hashLoginPassword(password: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(LOGIN_PASSWORD_HMAC_KEY.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(password.toByteArray(StandardCharsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }

    fun hmacSha1Base64(key: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "HmacSHA1"))
        val digest = mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }

    fun signQueryParams(params: LinkedHashMap<String, String>, token: String, tokenSecret: String): String {
        val query = params.entries.joinToString("&") { "${it.key}=${it.value}" }
        return hmacSha1Base64("$token&$tokenSecret", query)
    }

    fun decryptDevicePassword(uid: String, hexEncrypted: String?): String {
        if (hexEncrypted.isNullOrEmpty()) return "888888"
        if (uid.length < 16) return ""
        val keyBytes = uid.substring(0, 16).toByteArray(StandardCharsets.UTF_8)
        val cipherBytes = hexToBytes(hexEncrypted) ?: return ""
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"))
        return String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
    }

    fun genNonce(length: Int): String {
        val chars = CharArray(length)
        for (i in 0 until length) {
            chars[i] = NONCE_CHARS[random.nextInt(NONCE_CHARS.length)]
        }
        return String(chars)
    }

    fun computeP2pAuthPassword(nonce: String, viewPassword: String): String {
        val sig = hmacSha1Base64(viewPassword, "user=xiaoyiuser&nonce=$nonce")
        return if (sig.length > 15) sig.substring(0, 15) else sig
    }

    /**
     * Matches official com.ants360.yicamera.util.h1.a(pinCode, uid):
     * Empty PIN stays ""; non-empty PIN is Base64(HMAC-SHA1(key = uid, data = pinCode)).
     */
    fun hashDevicePin(pinCode: String, uid: String): String {
        if (pinCode.isEmpty()) return ""
        val key = uid.ifBlank { "04b1aa5fb31e185f" }
        return hmacSha1Base64(key, pinCode)
    }

    /**
     * Matches official GenerateAndScanBarcodeActivity.o2(str, isPassword):
     * - SSID (isPassword=false): Base64(UTF-8 bytes)
     * - Password (isPassword=true): XOR each char i with QR_WIFI_XOR_KEY[i % 70]
     *   (keeping the original char if XOR produces 0), then Base64(UTF-8 bytes).
     */
    fun encodeWifiFieldForQr(value: String, obfuscatePassword: Boolean): String {
        val bytes = if (obfuscatePassword) {
            val out = CharArray(value.length)
            for (i in value.indices) {
                val orig = value[i]
                val xored = (orig.code xor QR_WIFI_XOR_KEY[i % QR_WIFI_XOR_KEY.length].code).toChar()
                out[i] = if (xored.code == 0) orig else xored
            }
            String(out).toByteArray(StandardCharsets.UTF_8)
        } else {
            value.toByteArray(StandardCharsets.UTF_8)
        }
        return Base64.getEncoder().encodeToString(bytes)
    }

    /**
     * Matches official GenerateAndScanBarcodeActivity.m2(switchWifi = false):
     * `b=<bindKey>&s=<Base64(ssid)>&p=<Base64(xor(password))>`
     */
    fun buildPairingQrPayload(bindKey: String, ssid: String, wifiPassword: String): String {
        val s = encodeWifiFieldForQr(ssid, obfuscatePassword = false)
        val p = encodeWifiFieldForQr(wifiPassword, obfuscatePassword = true)
        return "b=$bindKey&s=$s&p=$p"
    }

    /**
     * Matches official GenerateAndScanBarcodeActivity.m2(switchWifi = true):
     * `t=1&s=<Base64(ssid)>&p=<Base64(xor(password))>&d=<showDid>`
     */
    fun buildSwitchWifiQrPayload(showDid: String, ssid: String, wifiPassword: String): String {
        val s = encodeWifiFieldForQr(ssid, obfuscatePassword = false)
        val p = encodeWifiFieldForQr(wifiPassword, obfuscatePassword = true)
        return "t=1&s=$s&p=$p&d=$showDid"
    }

    /**
     * Matches official f0.j0() used by /v2/qrcode/get_bindkey and /v2/qrcode/check_bindkey.
     */
    fun utcShiftedTimestampMs(): Long {
        val cal = Calendar.getInstance()
        cal.add(Calendar.MILLISECOND, -(cal.get(Calendar.ZONE_OFFSET) + cal.get(Calendar.DST_OFFSET)))
        return cal.timeInMillis
    }

    fun decryptVideoIFrameInPlace(frameData: ByteArray, viewPassword: String) {
        if (frameData.size < 36 || viewPassword.isEmpty()) return
        val key = "${viewPassword}0".toByteArray(StandardCharsets.US_ASCII)
        if (key.size != 16 && key.size != 24 && key.size != 32) return
        try {
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
            val block1 = cipher.doFinal(frameData, 4, 16)
            if (block1.size == 16) {
                System.arraycopy(block1, 0, frameData, 4, 16)
            }
            val block2 = cipher.doFinal(frameData, 20, 16)
            if (block2.size == 16) {
                System.arraycopy(block2, 0, frameData, 20, 16)
            }
        } catch (_: Exception) {
            // Keep raw frame bytes on unexpected key length or cipher error
        }
    }

    fun decryptAudioFrameInPlace(frameData: ByteArray, viewPassword: String) {
        transformAudioBlocksInPlace(frameData, viewPassword, Cipher.DECRYPT_MODE)
    }

    fun encryptAudioFrameInPlace(frameData: ByteArray, viewPassword: String) {
        transformAudioBlocksInPlace(frameData, viewPassword, Cipher.ENCRYPT_MODE)
    }

    private fun transformAudioBlocksInPlace(frameData: ByteArray, viewPassword: String, mode: Int) {
        if (frameData.size < 16 || viewPassword.isEmpty()) return
        val key = "${viewPassword}0".toByteArray(StandardCharsets.US_ASCII)
        if (key.size != 16 && key.size != 24 && key.size != 32) return
        try {
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(mode, SecretKeySpec(key, "AES"))
            val blockCount = frameData.size / 16
            for (i in 0 until blockCount) {
                val offset = i * 16
                val transformed = cipher.doFinal(frameData, offset, 16)
                if (transformed.size == 16) {
                    System.arraycopy(transformed, 0, frameData, offset, 16)
                }
            }
        } catch (_: Exception) {
            // Keep raw audio bytes on cipher error
        }
    }

    fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = hex[i * 2].digitToIntOrNull(16) ?: return null
            val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}
