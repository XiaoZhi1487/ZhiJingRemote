package com.zhijing.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 遥测缓存：状态写入、心跳频率统计与复位 */
public class TelemetryTest {

    @Test
    public void heartbeatRateNeedsAtLeastOneInterval() {
        Telemetry t = new Telemetry();
        assertEquals(-1.0, t.heartbeatRateHz(), 0.0001);
        t.acceptHeartbeat(1000, false, 0);
        assertEquals(-1.0, t.heartbeatRateHz(), 0.0001);
        t.acceptHeartbeat(2000, true, 4);
        assertEquals(1.0, t.heartbeatRateHz(), 0.0001);
    }

    @Test
    public void heartbeatUpdatesArmAndMode() {
        Telemetry t = new Telemetry();
        t.acceptHeartbeat(1000, true, 4);
        assertTrue(t.armed);
        assertEquals(4, t.customMode);
        t.acceptHeartbeat(2000, false, 0);
        assertFalse(t.armed);
        assertEquals(0, t.customMode);
    }

    @Test
    public void attitudeAndBatteryAreStored() {
        Telemetry t = new Telemetry();
        t.acceptAttitude(1.5f, -2.5f, 90f);
        assertTrue(t.attitudeSeen);
        assertEquals(1.5f, t.rollDeg, 0.001f);
        assertEquals(-2.5f, t.pitchDeg, 0.001f);
        assertEquals(90f, t.yawDeg, 0.001f);

        t.acceptSysStatus(22200);
        assertEquals(22200, t.voltageMv);
    }

    @Test
    public void resetClearsEverything() {
        Telemetry t = new Telemetry();
        t.acceptHeartbeat(1000, true, 4);
        t.acceptHeartbeat(2000, true, 4);
        t.acceptAttitude(1f, 2f, 3f);
        t.acceptSysStatus(22200);

        t.reset();

        assertEquals(0, t.lastHeartbeatMs);
        assertFalse(t.armed);
        assertEquals(-1, t.customMode);
        assertEquals(0, t.voltageMv);
        assertFalse(t.attitudeSeen);
        assertEquals(-1.0, t.heartbeatRateHz(), 0.0001);
    }

    @Test
    public void heartbeatRateTextFallsBackToNa() {
        Telemetry t = new Telemetry();
        assertEquals("N/A", t.heartbeatRateText("N/A"));
        t.acceptHeartbeat(1000, false, 0);
        t.acceptHeartbeat(1250, false, 0);
        assertEquals("4.0 Hz", t.heartbeatRateText("N/A"));
    }
}
