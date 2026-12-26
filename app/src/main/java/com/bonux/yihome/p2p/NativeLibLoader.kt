package com.bonux.yihome.p2p

import com.p2p.pppp_api.PPPP_APIs
import com.tutk.IOTC.AVAPIs
import com.tutk.IOTC.IOTCAPIs
import java.nio.charset.StandardCharsets

object NativeLibLoader {
    @Volatile
    private var tnpLoaded = false
    @Volatile
    private var tnpInitialized = false
    @Volatile
    private var tutkLoaded = false
    @Volatile
    private var tutkInitialized = false

    private val tnpLock = Any()
    private val tutkLock = Any()

    fun ensureTnpInitialized(initString: String? = null, log: (String) -> Unit = {}) {
        synchronized(tnpLock) {
            if (!tnpLoaded) {
                System.loadLibrary("PPPP_API")
                tnpLoaded = true
                val ver = runCatching { "0x" + Integer.toHexString(PPPP_APIs.PPPP_GetAPIVersion()) }
                    .getOrDefault("unknown")
                log("Loaded libPPPP_API.so (ver=$ver)")
            }
            if (!tnpInitialized) {
                val initBytes = if (!initString.isNullOrBlank()) {
                    initString.toByteArray(StandardCharsets.US_ASCII)
                } else {
                    byteArrayOf(0)
                }
                val ret = PPPP_APIs.PPPP_Initialize(initBytes, 12)
                PPPP_APIs.PPPP_Config_Debug(0.toByte(), 0)
                log("PPPP_Initialize ret=$ret")
                tnpInitialized = ret == PPPP_APIs.ERROR_PPPP_SUCCESSFUL ||
                    ret == PPPP_APIs.ERROR_PPPP_ALREADY_INITIALIZED
            }
        }
    }

    fun ensureTutkInitialized(log: (String) -> Unit = {}) {
        synchronized(tutkLock) {
            if (!tutkLoaded) {
                System.loadLibrary("IOTCAPIs")
                runCatching { System.loadLibrary("sCHL") }
                System.loadLibrary("AVAPIs")
                tutkLoaded = true
                val ver = IntArray(1)
                runCatching { IOTCAPIs.IOTC_Get_Version(ver) }
                val v = ver[0]
                log("Loaded TUTK libs (IOTC=${(v ushr 24) and 0xFF}.${(v ushr 16) and 0xFF}.${(v ushr 8) and 0xFF}.${v and 0xFF})")
            }
            if (!tutkInitialized) {
                val iotcRet = IOTCAPIs.IOTC_Initialize2(0)
                val avRet = AVAPIs.avInitialize(4)
                log("IOTC_Initialize2=$iotcRet, avInitialize=$avRet")
                tutkInitialized = (iotcRet >= 0 || iotcRet == IOTCAPIs.IOTC_ER_ALREADY_INITIALIZED) &&
                    (avRet >= 0 || avRet == AVAPIs.AV_ER_ALREADY_INITIALIZED)
            }
        }
    }
}
