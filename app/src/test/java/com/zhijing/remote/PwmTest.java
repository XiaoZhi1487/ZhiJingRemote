package com.zhijing.remote;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** 摇杆量到 PWM 的映射，以及通道边界 */
public class PwmTest {

    @Test
    public void stickCenterMapsToPwmCenter() {
        assertEquals(Pwm.CENTER, Pwm.fromStick(0f));
    }

    @Test
    public void stickExtremesMapToFullRange() {
        assertEquals(Pwm.MAX, Pwm.fromStick(1f));
        assertEquals(Pwm.MIN, Pwm.fromStick(-1f));
    }

    @Test
    public void stickBeyondRangeIsClamped() {
        assertEquals(Pwm.MAX, Pwm.fromStick(3.5f));
        assertEquals(Pwm.MIN, Pwm.fromStick(-3.5f));
    }

    @Test
    public void halfDeflectionMapsToQuarterSpan() {
        assertEquals(1750, Pwm.fromStick(0.5f));
        assertEquals(1250, Pwm.fromStick(-0.5f));
    }

    @Test
    public void clampKeepsPwmInRange() {
        assertEquals(Pwm.MIN, Pwm.clamp(0));
        assertEquals(Pwm.MAX, Pwm.clamp(4000));
        assertEquals(1600, Pwm.clamp(1600));
    }

    @Test
    public void unusedChannelSentinelIsUint16Max() {
        assertEquals(65535, Pwm.IGNORE);
    }
}
