package com.tutk.IOTC;

public class IOTCAPIs {
    public static final int IOTC_ER_NoERROR = 0;
    public static final int IOTC_ER_ALREADY_INITIALIZED = -3;
    public static final int IOTC_ER_TIMEOUT = -13;
    public static final int IOTC_ER_INVALID_SID = -14;
    public static final int IOTC_ER_CAN_NOT_FIND_DEVICE = -19;
    public static final int IOTC_ER_SESSION_CLOSE_BY_REMOTE = -22;
    public static final int IOTC_ER_REMOTE_TIMEOUT_DISCONNECT = -23;
    public static final int IOTC_ER_DEVICE_NOT_LISTENING = -24;
    public static final int IOTC_ER_NETWORK_UNREACHABLE = -41;
    public static final int IOTC_ER_DEVICE_EXCEED_MAX_SESSION = -48;
    public static final int IOTC_ER_DEVICE_OFFLINE = -90;

    public static native int IOTC_Connect_ByUID_Parallel(String uid, int sid);

    public static native int IOTC_Connect_Stop_BySID(int sid);

    public static native int IOTC_DeInitialize();

    public static native int IOTC_Get_SessionID();

    public static native void IOTC_Get_Version(int[] version);

    public static native int IOTC_Initialize2(int udpPort);

    public static native int IOTC_Session_Check_Ex(int sid, St_SInfoEx sInfo);

    public static native void IOTC_Session_Close(int sid);

    public static native int IOTC_Session_Get_Free_Channel(int sid);

    public static native void IOTC_Set_Max_Session_Number(int num);
}
