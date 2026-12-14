package com.example.stepraid.gps;

import org.junit.Test;
import static org.junit.Assert.*;

public class GpsProtocolTest {
    @Test
    public void onlyExplicitRootRequestsFromOurProviderCanClearTheFlag() {
        assertTrue(GpsProtocol.shouldClearMock(GpsProtocol.APP_PACKAGE, true, true, 1));
        assertFalse(GpsProtocol.shouldClearMock("another.app", true, true, 1));
        assertFalse(GpsProtocol.shouldClearMock(null, true, true, 1));
        assertFalse(GpsProtocol.shouldClearMock(GpsProtocol.APP_PACKAGE, false, true, 1));
        assertFalse(GpsProtocol.shouldClearMock(GpsProtocol.APP_PACKAGE, true, false, 1));
        assertFalse(GpsProtocol.shouldClearMock(GpsProtocol.APP_PACKAGE, true, true, 2));
    }

    @Test
    public void rootedModeRequiresBothAClearedFlagAndHookAcknowledgement() {
        assertTrue(GpsProtocol.matchesMode(true, false, true));
        assertFalse(GpsProtocol.matchesMode(true, true, true));
        assertFalse(GpsProtocol.matchesMode(true, false, false));
        assertFalse(GpsProtocol.matchesMode(true, true, false));
    }

    @Test
    public void standardModeMustRemainMockEvenWhenTheHookIsInstalled() {
        assertTrue(GpsProtocol.matchesMode(false, true, false));
        assertFalse(GpsProtocol.matchesMode(false, false, true));
        assertFalse(GpsProtocol.matchesMode(false, false, false));
        assertFalse(GpsProtocol.matchesMode(false, true, true));
    }
}
