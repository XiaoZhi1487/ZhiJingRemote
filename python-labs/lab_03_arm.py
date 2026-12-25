# -*- coding: utf-8 -*-
"""
实验 3：解锁与上锁（第一次让飞控状态发生变化）。

文件作用：
    通过 COMMAND_LONG 发 MAV_CMD_COMPONENT_ARM_DISARM（400）命令，
    param1=1 解锁、param1=0 上锁，并读 COMMAND_ACK 判断结果。

    对应《Pixhawk 6C 玻璃机器人完整教程》第 20 章 PC 端编程·实验 3。

安全提醒：
    解锁前务必确认执行机构（电机/气泵/风机）已断开！本实验只看状态变化。

运行：
    python lab_03_arm.py arm      # 解锁
    python lab_03_arm.py disarm   # 上锁
"""

import sys
from lab_common import (connect, send_command,
                        MAV_CMD_ARM_DISARM, MAV_RESULT_ACCEPTED)


def main():
    # 从命令行参数取动作，默认 arm（解锁）
    action = sys.argv[1] if len(sys.argv) > 1 else 'arm'

    # 连接飞控
    master = connect()

    if action == 'arm':
        # 发解锁命令：param1=1 表示解锁
        result = send_command(master, MAV_CMD_ARM_DISARM, p1=1)
        # result==0 表示成功，否则打印返回码
        print("解锁结果:", "成功" if result == MAV_RESULT_ACCEPTED else result)

    elif action == 'disarm':
        # 发上锁命令：param1=0 表示上锁
        result = send_command(master, MAV_CMD_ARM_DISARM, p1=0)
        print("上锁结果:", "成功" if result == MAV_RESULT_ACCEPTED else result)

    else:
        # 参数非法时提示用法
        print("用法: python lab_03_arm.py arm|disarm")


if __name__ == '__main__':
    main()
