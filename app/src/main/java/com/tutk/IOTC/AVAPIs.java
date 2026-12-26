package com.tutk.IOTC;

public class AVAPIs {
    public static final int AV_ER_NoERROR = 0;
    public static final int AV_ER_WRONG_VIEWACCorPWD = -20009;
    public static final int AV_ER_INVALID_SID = -20010;
    public static final int AV_ER_TIMEOUT = -20011;
    public static final int AV_ER_DATA_NOREADY = -20012;
    public static final int AV_ER_INCOMPLETE_FRAME = -20013;
    public static final int AV_ER_LOSED_THIS_FRAME = -20014;
    public static final int AV_ER_SESSION_CLOSE_BY_REMOTE = -20015;
    public static final int AV_ER_REMOTE_TIMEOUT_DISCONNECT = -20016;
    public static final int AV_ER_CLIENT_EXIT = -20018;
    public static final int AV_ER_ALREADY_INITIALIZED = -20031;

    public static native int avClientCleanAudioBuf(int avIndex);

    public static native int avClientCleanBuf(int avIndex);

    public static native int avClientCleanVideoBuf(int avIndex);

    public static native void avClientExit(int sid, int channel);

    public static native int avClientStart2(
            int sid,
            String account,
            String password,
            int timeoutSec,
            int[] srvType,
            int channel,
            int[] resend
    );

    public static native void avClientStop(int avIndex);

    public static native int avDeInitialize();

    public static native int avGetAVApiVer();

    public static native int avInitialize(int maxChannelNum);

    public static native int avRecvAudioData(
            int avIndex,
            byte[] audioData,
            int audioDataMaxSize,
            byte[] frameInfo,
            int frameInfoMaxSize,
            int[] frameNo
    );

    public static native int avRecvFrameData2(
            int avIndex,
            byte[] frameData,
            int frameDataMaxSize,
            int[] actualFrameSize,
            int[] expectedFrameSize,
            byte[] frameInfo,
            int frameInfoMaxSize,
            int[] actualFrameInfoSize,
            int[] frameNo
    );

    public static native int avRecvIOCtrl(
            int avIndex,
            int[] ioType,
            byte[] ioCtrlBuf,
            int ioCtrlBufMaxSize,
            int timeoutMs
    );

    public static native int avSendAudioData(
            int avIndex,
            byte[] audioData,
            int audioDataSize,
            byte[] frameInfo,
            int frameInfoSize
    );

    public static native int avSendIOCtrl(
            int avIndex,
            int ioType,
            byte[] ioCtrlData,
            int ioCtrlDataSize
    );

    public static native int avSendIOCtrlExit(int avIndex);

    public static native void avServExit(int sid, int channel);

    public static native int avServStart(
            int sid,
            String account,
            String password,
            int timeoutSec,
            int servType,
            int channel
    );

    public static native void avServStop(int avIndex);
}
