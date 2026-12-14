package com.example.stepraid.gps;

public final class GpsProtocol {
    public static final String APP_PACKAGE = "com.example.stepraid";
    public static final String SIMULATED = APP_PACKAGE + ".simulated";
    public static final String ROOTED = APP_PACKAGE + ".rooted";
    public static final String VERSION = APP_PACKAGE + ".gpsProtocol";
    public static final String SESSION = APP_PACKAGE + ".gpsSession";
    public static final String ACK = APP_PACKAGE + ".rootHookApplied";
    public static final int CURRENT_VERSION = 1;

    private GpsProtocol() {}

    public static boolean shouldClearMock(String owner, boolean simulated, boolean rooted, int version) {
        return APP_PACKAGE.equals(owner) && simulated && rooted && version == CURRENT_VERSION;
    }

    public static boolean matchesMode(boolean rooted, boolean mock, boolean acknowledged) {
        return rooted ? !mock && acknowledged : mock && !acknowledged;
    }
}
