# -*- coding: utf-8 -*-
"""
实验 4：虚拟摇杆（让轮子动起来）。

文件作用：
    发 RC_CHANNELS_OVERRIDE 控制 chan3（油门），让 MG6012 轮子正转/反转。
    关键：必须「持续循环发」（10Hz），停发超过 RC_FS_TIMEOUT 会触发 failsafe。

    对应《Pixhawk 6C 玻璃机器人完整教程》第 20 章 PC 端编程·实验 4。

安全提醒：
    会让电机转动，务必先把机器人架空、远离人和异物！

运行：
    python lab_04_rc.py forward    # 前进 2 秒
    python lab_04_rc.py backward   # 后退 2 秒
    python lab_04_rc.py stop       # 停车（回中）
"""

import sys
import time
from lab_common import connect, send_heartbeat, send_rc


def main():
    # 从命令行参数取动作，默认 forward（前进）
    action = sys.argv[1] if len(sys.argv) > 1 else 'forward'

    # 连接飞控
    master = connect()

    # 根据动作确定 chan3（油门）的目标值：>1500 前进，<1500 后退，=1500 停车
    if action == 'forward':
        ch3 = 1700
    elif action == 'backward':
        ch3 = 1300
    elif action == 'stop':
        ch3 = 1500
    else:
        print("用法: python lab_04_rc.py forward|backward|stop")
        return

    # 持续发 2 秒，每 100ms 一次（10Hz「喂狗」），期间顺带发心跳
    t_end = time.time() + 2
    while time.time() < t_end:
        send_heartbeat(master)      # 1Hz 心跳（这里每循环都发也没关系）
        send_rc(master, ch3=ch3)    # 发摇杆，chan3 为目标值
        time.sleep(0.1)             # 100ms，凑成 10Hz

    # 结束后回中（chan3=1500），避免飞控继续维持油门
    send_rc(master, ch3=1500)
    print("已回中停车")


if __name__ == '__main__':
    main()
