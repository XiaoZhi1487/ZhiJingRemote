package com.zhijing.remote;

/**
 * PWM 通道约定与摇杆映射。
 * 单独成类是为了能脱离 Android 环境做单元测试。
 */
public final class Pwm {

    public static final int MIN = 1000;
    public static final int MAX = 2000;
    public static final int CENTER = 1500; // 中位
    public static final int OFF = 1300;    // 关
    public static final int ON = 1800;     // 开

    /** 摇杆满量程对应的 PWM 偏移量（±500） */
    public static final int STICK_SPAN = 500;

    /**
     * MAVLink 中 RC_CHANNELS_OVERRIDE 未使用通道的取值：UINT16_MAX 表示“忽略该通道”。
     * 若填 0 会被部分固件当成“强制拉到最小”，因此必须显式置为 65535。
     */
    public static final int IGNORE = 0xFFFF;

    private Pwm() {
    }

    /** 摇杆量 [-1, 1] → PWM [1000, 2000] */
    public static int fromStick(float stick) {
        float clamped = Math.max(-1f, Math.min(1f, stick));
        return clamp(Math.round(CENTER + clamped * STICK_SPAN));
    }

    /** 限制到合法 PWM 区间 */
    public static int clamp(int value) {
        return Math.max(MIN, Math.min(MAX, value));
    }
}
