package com.tnp.model;

public class st_PPPP_Session {
    int Skt = -1;
    byte[] RemoteIP = new byte[16];
    int RemotePort = 0;
    byte[] MyLocalIP = new byte[16];
    int MyLocalPort = 0;
    byte[] MyWanIP = new byte[16];
    int MyWanPort = 0;
    int ConnectTime = 0;
    int ConnectTimeP2P = 0;
    int ConnectTimeRelay = 0;
    byte[] DID = new byte[24];
    byte bCorD = 0;
    byte bMode = 0;

    public static String bytes2Str(byte[] arr) {
        int i = 0;
        while (i < arr.length && arr[i] != 0) {
            i++;
        }
        return i == 0 ? "" : new String(arr, 0, i);
    }

    public int getSkt() {
        return Skt;
    }

    public String getRemoteIP() {
        return bytes2Str(RemoteIP);
    }

    public int getRemotePort() {
        return RemotePort;
    }

    public String getMyLocalIP() {
        return bytes2Str(MyLocalIP);
    }

    public int getMyLocalPort() {
        return MyLocalPort;
    }

    public String getMyWanIP() {
        return bytes2Str(MyWanIP);
    }

    public int getMyWanPort() {
        return MyWanPort;
    }

    public int getConnectTime() {
        return ConnectTime;
    }

    public int getConnectTimeP2P() {
        return ConnectTimeP2P;
    }

    public int getConnectTimeRelay() {
        return ConnectTimeRelay;
    }

    public String getDID() {
        return bytes2Str(DID);
    }

    public int getCorD() {
        return bCorD & 0xFF;
    }

    public int getMode() {
        return bMode & 0xFF;
    }
}
