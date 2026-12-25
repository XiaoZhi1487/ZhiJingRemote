package com.zhijing.remote;

/**
 * 电池电压换算（按电芯数自适应 4S~6S）与告警分级。
 * 电芯数由“本次会话观测到的最高电压 / 4.2V”推断，避免写死一个电池规格。
 */
public final class BatteryMath {

    public static final int MIN_CELLS = 2;
    public static final int MAX_CELLS = 6;

    /** 单芯满电 4.2V */
    public static final float CELL_FULL = 4.20f;
    /** 单芯告警阈值（低于此值显示橙色） */
    public static final float CELL_WARN = 3.60f;
    /** 单芯严重阈值（低于此值显示红色并提示返航） */
    public static final float CELL_CRITICAL = 3.45f;
    /** 单芯耗尽参考点，用于绘制电量条 */
    public static final float CELL_EMPTY = 3.30f;

    public enum Level { NONE, OK, WARN, CRITICAL }

    private BatteryMath() {
    }

    /** 由观测到的最高电压推断电芯数，无法判断时返回 0 */
    public static int inferCellCount(float maxVolts) {
        if (maxVolts <= 0f) {
            return 0;
        }
        int cells = Math.round(maxVolts / CELL_FULL);
        return Math.max(MIN_CELLS, Math.min(MAX_CELLS, cells));
    }

    /** 单芯电压；cells<=0 时直接返回整包电压 */
    public static float cellVoltage(float volts, int cells) {
        return cells > 0 ? volts / cells : volts;
    }

    /** 电量条填充比例 0~1 */
    public static float fillFraction(float volts, int cells) {
        float cell = cellVoltage(volts, cells);
        return clamp((cell - CELL_EMPTY) / (CELL_FULL - CELL_EMPTY), 0f, 1f);
    }

    public static Level level(float volts, int cells) {
        if (volts <= 0f) {
            return Level.NONE;
        }
        float cell = cellVoltage(volts, cells);
        if (cell < CELL_CRITICAL) {
            return Level.CRITICAL;
        }
        if (cell < CELL_WARN) {
            return Level.WARN;
        }
        return Level.OK;
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
