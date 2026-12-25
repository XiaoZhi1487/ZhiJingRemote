package com.zhijing.remote;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import io.dronefleet.mavlink.common.MavResult;

/** Rover 模式名与命令回执文案 */
public class MavTextsTest {

    @Test
    public void roverModesAreNotCopterModes() {
        assertEquals("MANUAL(0)", MavTexts.modeName(0));
        assertEquals("HOLD(4)", MavTexts.modeName(4));
        // Rover: 9 是 CIRCLE，Copter 才是 RTL
        assertEquals("CIRCLE(9)", MavTexts.modeName(9));
        assertEquals("AUTO(10)", MavTexts.modeName(10));
        assertEquals("RTL(11)", MavTexts.modeName(11));
        assertEquals("SMART_RTL(12)", MavTexts.modeName(12));
        assertEquals("GUIDED(15)", MavTexts.modeName(15));
    }

    @Test
    public void unknownModeKeepsRawValue() {
        assertEquals("UNKNOWN(99)", MavTexts.modeName(99));
    }

    @Test
    public void commandResultIsReadable() {
        assertEquals("已执行", MavTexts.commandResult(MavResult.MAV_RESULT_ACCEPTED));
        assertEquals("被拒绝", MavTexts.commandResult(MavResult.MAV_RESULT_DENIED));
        assertEquals("执行失败", MavTexts.commandResult(MavResult.MAV_RESULT_FAILED));
        assertEquals("未知回执", MavTexts.commandResult(null));
    }
}
