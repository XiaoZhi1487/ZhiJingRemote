package com.zhijing.remote;

import java.util.Locale;

/**
 * 飞控遥测缓存：接收线程写入、UI 线程读取。
 * 字段用 volatile 保证可见性；心跳间隔统计加锁保证一致性。
 */
public final class Telemetry {

    private static final int HB_WINDOW = 10;

    public volatile long lastHeartbeatMs = 0;
    public volatile boolean armed = false;
    public volatile long customMode = -1;
    public volatile int voltageMv = 0;
    public volatile float rollDeg = 0f;
    public volatile float pitchDeg = 0f;
    public volatile float yawDeg = 0f;
    public volatile float vfrAltitude = 0f;
    public volatile float vfrSpeed = 0f;
    public volatile float vfrHeading = 0f;
    public volatile boolean attitudeSeen = false;

    /** 心跳到达时间环形窗口，用于计算心跳频率 */
    private final long[] hbIntervals = new long[HB_WINDOW];
    private int hbCount = 0;
    private int hbIdx = 0;

    public void acceptHeartbeat(long nowMs, boolean armedState, long mode) {
        long previous;
        synchronized (this) {
            previous = lastHeartbeatMs;
            if (previous > 0) {
                hbIntervals[hbIdx % HB_WINDOW] = nowMs - previous;
                hbIdx++;
                hbCount = Math.min(hbCount + 1, HB_WINDOW);
            }
        }
        lastHeartbeatMs = nowMs;
        armed = armedState;
        customMode = mode;
    }

    public void acceptSysStatus(int millivolts) {
        voltageMv = millivolts;
    }

    public void acceptAttitude(float roll, float pitch, float yaw) {
        rollDeg = roll;
        pitchDeg = pitch;
        yawDeg = yaw;
        attitudeSeen = true;
    }

    public void acceptVfrHud(float altitude, float groundspeed, float heading) {
        vfrAltitude = altitude;
        vfrSpeed = groundspeed;
        vfrHeading = heading;
    }

    /** 心跳频率（Hz）；样本不足时返回 -1 */
    public synchronized double heartbeatRateHz() {
        if (hbCount < 1) {
            return -1;
        }
        long sum = 0;
        for (int i = 0; i < hbCount; i++) {
            sum += hbIntervals[i];
        }
        double avgMs = (double) sum / hbCount;
        return avgMs <= 0 ? -1 : 1000.0 / avgMs;
    }

    /** 心跳频率文本（N/A 或 x.x Hz） */
    public String heartbeatRateText(String naText) {
        double hz = heartbeatRateHz();
        return hz < 0 ? naText : String.format(Locale.US, "%.1f Hz", hz);
    }

    public void reset() {
        lastHeartbeatMs = 0;
        armed = false;
        customMode = -1;
        voltageMv = 0;
        rollDeg = 0f;
        pitchDeg = 0f;
        yawDeg = 0f;
        vfrAltitude = 0f;
        vfrSpeed = 0f;
        vfrHeading = 0f;
        attitudeSeen = false;
        synchronized (this) {
            hbCount = 0;
            hbIdx = 0;
            for (int i = 0; i < hbIntervals.length; i++) {
                hbIntervals[i] = 0;
            }
        }
    }
}
