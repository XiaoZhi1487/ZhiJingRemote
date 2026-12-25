# -*- coding: utf-8 -*-
"""
实验 6：完整小地面站（综合）。

文件作用：
    一个脚本把前面所有实验串起来：发心跳 + 读状态 + 键盘控制虚拟摇杆 + 解锁/切模式。
    这就是你自研手机 App 的 Python 原型——照着它把逻辑移植到 Java(dronefleet) 即可。

    对应《Pixhawk 6C 玻璃机器人完整教程》第 20 章 PC 端编程·实验 6。

键盘操作：
    W 前进 / S 后退 / A 左转 / D 右转 / 空格停车 / Q 退出

安全提醒：
    会让电机转动，务必先架空机器人！
"""

import sys
import threading
import time
from lab_common import (connect, send_heartbeat, send_rc, send_command,
                        MAV_CMD_ARM_DISARM, MAV_CMD_SET_MODE, MAV_RESULT_ACCEPTED)

# 通道中位值
CENTER = 1500

# 摇杆当前值（主线程发、键盘线程改，简单起见用全局变量 + running 标志）
steer = CENTER      # CH1 转向：<1500 左转，>1500 右转
throttle = CENTER   # CH3 油门：>1500 前进，<1500 后退
running = True


def key_loop():
    """键盘线程：读按键更新 steer/throttle，q 退出（Windows 用 msvcrt 非阻塞读键）。"""
    global steer, throttle, running
    try:
        import msvcrt  # Windows 专用非阻塞按键模块
    except ImportError:
        # 非 Windows 平台无 msvcrt，直接提示退出（本脚本主要面向 Windows）
        print("本脚本键盘控制仅支持 Windows")
        running = False
        return

    while running:
        # 没有按键时短暂休眠，避免空转占满 CPU
        if not msvcrt.kbhit():
            time.sleep(0.05)
            continue
        # 读一个字符并转小写（getch 返回 bytes）
        k = msvcrt.getch().decode('utf-8', errors='ignore').lower()

        if k == 'w':        # 前进
            throttle = 1700
        elif k == 's':      # 后退
            throttle = 1300
        elif k == 'a':      # 左转
            steer = 1300
        elif k == 'd':      # 右转
            steer = 1700
        elif k == ' ':      # 空格停车
            steer = CENTER
            throttle = CENTER
        elif k == 'q':      # 退出
            running = False


def main():
    global running
    # 连接飞控
    master = connect()
    print("键盘: W前进 S后退 A左转 D右转 空格停车 Q退出")

    # 先解锁（执行机构需断开！）
    r = send_command(master, MAV_CMD_ARM_DISARM, p1=1)
    print("解锁:", "成功" if r == MAV_RESULT_ACCEPTED else r)

    # 启动键盘线程，后台读按键
    threading.Thread(target=key_loop, daemon=True).start()

    # 主循环：1Hz 心跳 + 10Hz 摇杆
    try:
        tick = 0
        while running:
            # 每 10 次循环发一条心跳（约 1Hz）
            if tick % 10 == 0:
                send_heartbeat(master)
            # 每次都发摇杆（10Hz 喂狗）
            send_rc(master, ch1=steer, ch3=throttle)
            tick += 1
            time.sleep(0.1)   # 100ms
    finally:
        # 退出前：摇杆回中停车 + 上锁，保证安全
        send_rc(master, ch1=CENTER, ch3=CENTER)
        send_command(master, MAV_CMD_ARM_DISARM, p1=0)
        print("已停车并上锁")


if __name__ == '__main__':
    main()
