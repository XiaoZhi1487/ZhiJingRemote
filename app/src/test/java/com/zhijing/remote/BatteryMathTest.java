package com.zhijing.remote;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** 电池电芯推断、告警分级与电量条比例 */
public class BatteryMathTest {

    @Test
    public void infersCellCountFromObservedMax() {
        assertEquals(6, BatteryMath.inferCellCount(25.2f));
        assertEquals(6, BatteryMath.inferCellCount(24.5f));
        assertEquals(4, BatteryMath.inferCellCount(16.8f));
        assertEquals(3, BatteryMath.inferCellCount(12.6f));
        assertEquals(0, BatteryMath.inferCellCount(0f));
        assertEquals(0, BatteryMath.inferCellCount(-1f));
    }

    @Test
    public void cellCountIsClampedToSupportedRange() {
        assertEquals(BatteryMath.MAX_CELLS, BatteryMath.inferCellCount(60f));
        assertEquals(BatteryMath.MIN_CELLS, BatteryMath.inferCellCount(3f));
    }

    @Test
    public void levelUsesPerCellVoltage() {
        // 6S 满电
        assertEquals(BatteryMath.Level.OK, BatteryMath.level(24.0f, 6));
        // 6S 21.0V → 3.50V/芯
        assertEquals(BatteryMath.Level.WARN, BatteryMath.level(21.0f, 6));
        // 6S 20.0V → 3.33V/芯
        assertEquals(BatteryMath.Level.CRITICAL, BatteryMath.level(20.0f, 6));
        assertEquals(BatteryMath.Level.NONE, BatteryMath.level(-1f, 6));
    }

    @Test
    public void fillFractionSpansEmptyToFull() {
        assertEquals(1f, BatteryMath.fillFraction(25.2f, 6), 0.001f);
        assertEquals(0f, BatteryMath.fillFraction(19.8f, 6), 0.001f);
        assertEquals(0.5f, BatteryMath.fillFraction(22.5f, 6), 0.001f);
    }

    @Test
    public void cellVoltageFallsBackWhenCellCountUnknown() {
        assertEquals(12.0f, BatteryMath.cellVoltage(12.0f, 0), 0.001f);
        assertEquals(4.0f, BatteryMath.cellVoltage(24.0f, 6), 0.001f);
    }
}
