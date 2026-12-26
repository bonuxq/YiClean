package com.p2p.pppp_api;

import com.tnp.model.st_PPPP_NetInfo;
import com.tnp.model.st_PPPP_Session;

public class PPPP_APIs {
    public static final int ERROR_PPPP_SUCCESSFUL = 0;
    public static final int ERROR_PPPP_NOT_INITIALIZED = -3001;
    public static final int ERROR_PPPP_ALREADY_INITIALIZED = -3002;
    public static final int ERROR_PPPP_TIME_OUT = -3003;
    public static final int ERROR_PPPP_INVALID_ID = -3004;
    public static final int ERROR_PPPP_INVALID_PARAMETER = -3005;
    public static final int ERROR_PPPP_DEVICE_NOT_ONLINE = -3006;
    public static final int ERROR_PPPP_FAIL_TO_RESOLVE_NAME = -3007;
    public static final int ERROR_PPPP_INVALID_PREFIX = -3008;
    public static final int ERROR_PPPP_ID_OUT_OF_DATE = -3009;
    public static final int ERROR_PPPP_NO_RELAY_SERVER_AVAILABLE = -3010;
    public static final int ERROR_PPPP_INVALID_SESSION_HANDLE = -3011;
    public static final int ERROR_PPPP_SESSION_CLOSED_REMOTE = -3012;
    public static final int ERROR_PPPP_SESSION_CLOSED_TIMEOUT = -3013;
    public static final int ERROR_PPPP_SESSION_CLOSED_CALLED = -3014;
    public static final int ERROR_PPPP_REMOTE_SITE_BUFFER_FULL = -3015;
    public static final int ERROR_PPPP_USER_LISTEN_BREAK = -3016;
    public static final int ERROR_PPPP_MAX_SESSION = -3017;
    public static final int ERROR_PPPP_UDP_PORT_BIND_FAILED = -3018;
    public static final int ERROR_PPPP_USER_CONNECT_BREAK = -3019;
    public static final int ERROR_PPPP_SESSION_CLOSED_INSUFFICIENT_MEMORY = -3020;
    public static final int ERROR_PPPP_INVALID_APILICENSE = -3021;
    public static final int ERROR_PPPP_FAIL_TO_CREATE_THREAD = -3022;
    public static final int ERROR_PPPP_INVALID_SERVER_STRING = -3023;
    public static final int ERROR_PPPP_SESSION_SOCKET_ERROR = -3024;
    public static final int ERROR_PPPP_SESSION_DATA_ERROR = -3025;
    public static final int ERROR_PPPP_NO_AVAILABLE_P2P_SERVER = -3026;
    public static final int ERROR_PPPP_TCP_CONNECT_ERROR = -3027;
    public static final int ERROR_PPPP_TCP_SOCKET_ERROR = -3028;
    public static final int ERROR_PPPP_DEVICE_MAX_SESSION = -3029;
    public static final int ERROR_PPPP_INVALID_NONCE = -3031;
    public static final int ERROR_PPPP_INVALID_TICKET = -3032;
    public static final int ERROR_PPPP_INVALID_TIMESTAMP = -3033;
    public static final int ERROR_PPPP_INVALID_SIGNATURE = -3034;
    public static final int ERROR_PPPP_INVALID_PROXY = -3036;
    public static final int ERROR_PPPP_INVALID_TOKEN = -3037;
    public static final int ERROR_PPPP_INVALID_TOKEN_TIME = -3038;
    public static final int ERROR_PPPP_READ_DATA_ERROR = -3040;
    public static final int ERROR_PPPP_SEND_DATA_ERROR = -3041;
    public static final int ER_ANDROID_NULL = -5000;

    public static native int PPPP_Check(int sessionHandle, st_PPPP_Session sessionInfo);

    public static native int PPPP_CheckDevOnline(String targetId, String serverString, int timeoutSec, int[] lastLoginTime);

    public static native int PPPP_Check_Buffer(int sessionHandle, byte channel, int[] writeSize, int[] readSize);

    public static native int PPPP_Close(int sessionHandle);

    public static native int PPPP_Config_Debug(byte enable, int mask);

    public static native int PPPP_Connect(String targetId, byte enableLanSearch, int udpPort, String serverString, String licenseKey);

    public static native int PPPP_ConnectByServer(String targetId, byte enableLanSearch, int udpPort, String serverString, String licenseKey);

    public static native int PPPP_ConnectOnlyLanSearch(String targetId);

    public static native int PPPP_Connect_Break(String targetId);

    public static native int PPPP_DeInitialize();

    public static native int PPPP_ForceClose(int sessionHandle);

    public static native int PPPP_GetAPIVersion();

    public static native int PPPP_Initialize(byte[] parameter, int maxSession);

    public static native int PPPP_IsConnecting();

    public static native int PPPP_Listen(String myId, int timeoutSec, int udpPort, byte enableInternet, String serverString, String licenseKey);

    public static native int PPPP_Listen_Break();

    public static native int PPPP_LoginStatus_Check(byte[] loginStatus);

    public static native int PPPP_NetworkDetect(st_PPPP_NetInfo netInfo, int udpPort);

    public static native int PPPP_Probe(String serverString, int timeoutSec, byte[] outBuf, int bufLen);

    public static native int PPPP_Read(int sessionHandle, byte channel, byte[] dataBuf, int[] dataSize, int timeoutMs);

    public static native int PPPP_SendLogin();

    public static native int PPPP_Set_Log_Filename(String filename);

    public static native int PPPP_Share_Bandwidth(byte enable);

    public static native int PPPP_WakeUp(String targetId, String serverString, String licenseKey);

    public static native int PPPP_WakeUp_And_Connect(String targetId, byte enableLanSearch, int udpPort, String serverString, String licenseKey);

    public static native int PPPP_Write(int sessionHandle, byte channel, byte[] dataBuf, int dataSize);

    public void onIncomingConnectionCallback() {
    }

    public void onR2PMPCallback(int code) {
    }
}
