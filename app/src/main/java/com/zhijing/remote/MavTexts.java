package com.zhijing.remote;

import io.dronefleet.mavlink.common.MavResult;

/**
 * MAVLink 枚举值到可读文本的映射（纯函数，便于单元测试）。
 */
public final class MavTexts {

    private MavTexts() {
    }

    /**
     * Rover(ArduPilot) 的 custom_mode 定义。
     * 注意：不能沿用 Copter 的表（Copter 的 9 是 RTL，Rover 的 9 是 CIRCLE）。
     */
    public static String modeName(long mode) {
        switch ((int) mode) {
            case 0: return "MANUAL(0)";
            case 1: return "ACRO(1)";
            case 3: return "STEERING(3)";
            case 4: return "HOLD(4)";
            case 5: return "LOITER(5)";
            case 6: return "FOLLOW(6)";
            case 7: return "SIMPLE(7)";
            case 8: return "DOCK(8)";
            case 9: return "CIRCLE(9)";
            case 10: return "AUTO(10)";
            case 11: return "RTL(11)";
            case 12: return "SMART_RTL(12)";
            case 15: return "GUIDED(15)";
            case 16: return "INITIALISING(16)";
            default: return "UNKNOWN(" + mode + ")";
        }
    }

    /** COMMAND_ACK.result 的中文说明 */
    public static String commandResult(MavResult result) {
        if (result == null) {
            return "未知回执";
        }
        switch (result) {
            case MAV_RESULT_ACCEPTED: return "已执行";
            case MAV_RESULT_TEMPORARILY_REJECTED: return "暂时拒绝";
            case MAV_RESULT_DENIED: return "被拒绝";
            case MAV_RESULT_UNSUPPORTED: return "飞控不支持";
            case MAV_RESULT_FAILED: return "执行失败";
            case MAV_RESULT_IN_PROGRESS: return "执行中";
            case MAV_RESULT_CANCELLED: return "已取消";
            default: return result.name();
        }
    }
}
