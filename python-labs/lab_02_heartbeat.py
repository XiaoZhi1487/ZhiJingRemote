# -*- coding: utf-8 -*-
"""
实验 2：发心跳，当一名合格的地面站。

文件作用：
    连接飞控后，以 1Hz 持续发送 HEARTBEAT（地面站身份），
    让飞控知道「地面站在线」。只发心跳、不发任何控制指令，安全等级最高。

    这是后面所有控制（解锁/摇杆）的前提：飞控靠心跳判断地面站还在不在，
    不发心跳（且 FS_GCS_ENABLE=1 时）会触发 GCS 失联保护。

    对应《Pixhawk 6C 玻璃机器人完整教程》第 20 章 PC 端编程·实验 2。

运行：
    python lab_02_heartbeat.py   （Ctrl+C 停止）
"""

import time
from lab_common import connect, send_heartbeat


def main():
    # 连接飞控并等第一条心跳（内部已设好目标 system/component）
    master = connect()

    print("开始以 1Hz 发心跳，按 Ctrl+C 停止 ...")
    try:
        # 死循环：每 1 秒发一条心跳
        while True:
            # 发一条地面站心跳
            send_heartbeat(master)
            # 睡 1 秒，凑成 1Hz 的频率
            time.sleep(1)
    except KeyboardInterrupt:
        # 用户按 Ctrl+C 时优雅退出
        print("\n已停止发心跳")


if __name__ == '__main__':
    main()
