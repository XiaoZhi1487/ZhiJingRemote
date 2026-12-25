# -*- coding: utf-8 -*-
"""
实验 5：切模式（MANUAL / HOLD）。

文件作用：
    通过 COMMAND_LONG 发 MAV_CMD_DO_SET_MODE（176）命令切换飞控模式。
    param1=1（MAV_MODE_FLAG_CUSTOM_MODE_ENABLED），param2=custom_mode。
    Rover 常用模式号：0=MANUAL（手动），4=HOLD（保持，失联保护用）。

    对应《Pixhawk 6C 玻璃机器人完整教程》第 20 章 PC 端编程·实验 5。

运行：
    python lab_05_mode.py manual   # 手动模式
    python lab_05_mode.py hold     # 保持模式
"""

import sys
from lab_common import (connect, send_command,
                        MAV_CMD_SET_MODE, MAV_RESULT_ACCEPTED)


def main():
    # 从命令行参数取目标模式，默认 hold
    mode = sys.argv[1] if len(sys.argv) > 1 else 'hold'

    # 连接飞控
    master = connect()

    # 模式名 → custom_mode 数值
    if mode == 'manual':
        custom = 0    # MANUAL
    elif mode == 'hold':
        custom = 4    # HOLD
    else:
        print("用法: python lab_05_mode.py manual|hold")
        return

    # 发切模式命令：param1=1 启用自定义模式位，param2=目标模式号
    result = send_command(master, MAV_CMD_SET_MODE, p1=1, p2=custom)
    print(f"切到 {mode}(custom_mode={custom}) 结果:",
          "成功" if result == MAV_RESULT_ACCEPTED else result)


if __name__ == '__main__':
    main()
