# -*- coding: utf-8 -*-
"""
公共模块：连接、发心跳、发摇杆、发命令 + 等 ACK、判断解锁状态。

文件作用：
    所有实验脚本（lab_02 ~ lab_06）共用的底层工具函数，避免每个脚本重复写。
    对应《Pixhawk 6C 玻璃机器人完整教程》第 20 章的 mavlink_lab_common.py。

关键点：
    - 连接串统一在这里改（真机 TCP 5760 / SITL 仿真 udpin:14551）。
    - 所有「发」的函数都用了 master.target_system/component，
      这是连接后从心跳里读出来的飞控 ID（见 connect()）。
"""

import time
from pymavlink import mavutil

# 连接串：真机走 DroneBridge 的 TCP；用 SITL 仿真时改成 'udpin:0.0.0.0:14551'
CONN = 'tcp:192.168.2.1:5760'


def connect(conn_str=CONN):
    """建立连接并等第一条心跳，设置好目标 system / component。"""
    # 按连接串建立链路句柄
    master = mavutil.mavlink_connection(conn_str)
    # 阻塞等第一条心跳，返回的 hb 就是那条 HEARTBEAT 消息
    hb = master.wait_heartbeat()
    # pymavlink 2.4.x 必须手动设置目标 ID，否则后面发的消息飞控不理
    master.target_system = hb.get_srcSystem()
    master.target_component = hb.get_srcComponent()
    print(f"已连接飞控 system={master.target_system} component={master.target_component}")
    return master


def send_heartbeat(master):
    """以「地面站」身份发一条心跳，让飞控知道你在线。"""
    master.mav.heartbeat_send(
        mavutil.mavlink.MAV_TYPE_GCS,            # 6：我是地面站
        mavutil.mavlink.MAV_AUTOPILOT_INVALID,   # 8：我不是飞控
        0, 0, 0,                                 # base_mode / custom_mode / system_status 占位
        mavutil.mavlink.MAV_STATE_ACTIVE,        # 4：我活着
    )


def send_rc(master, ch1=1500, ch2=1500, ch3=1500, ch4=1500,
            ch5=1500, ch6=1500, ch7=1500, ch8=1500):
    """发虚拟摇杆 RC_OVERRIDE。

    注意：pymavlink 这个函数只接受 chan1~8 共 8 个通道参数，别多传。
    取值 1000~2000，中位 1500。
    """
    master.mav.rc_channels_override_send(
        master.target_system, master.target_component,
        ch1, ch2, ch3, ch4, ch5, ch6, ch7, ch8,
    )


def is_armed(master):
    """读一条心跳，判断飞控当前是否已解锁（未收到返回 None）。"""
    hb = master.recv_match(type='HEARTBEAT', blocking=True, timeout=3)
    if hb is None:
        return None
    # base_mode 是位掩码，取出 SAFETY_ARMED 位（128）判断
    return bool(hb.base_mode & mavutil.mavlink.MAV_MODE_FLAG_SAFETY_ARMED)


def send_command(master, cmd, p1=0, p2=0, p3=0, p4=0, p5=0, p6=0, p7=0):
    """发一条 COMMAND_LONG 并等待 COMMAND_ACK。

    返回 ack.result（0 = 成功），超时返回 None。
    """
    # confirmation=0 表示首次发送（非确认重发）
    master.mav.command_long_send(
        master.target_system, master.target_component,
        cmd, 0, p1, p2, p3, p4, p5, p6, p7,
    )
    # 等对应的命令回执
    ack = master.recv_match(type='COMMAND_ACK', blocking=True, timeout=5)
    if ack is None:
        return None
    return ack.result


# ==================== 常用枚举常量（方便其他脚本直接引用） ====================

MAV_CMD_ARM_DISARM = mavutil.mavlink.MAV_CMD_COMPONENT_ARM_DISARM  # 400 解锁/上锁
MAV_CMD_SET_MODE = mavutil.mavlink.MAV_CMD_DO_SET_MODE            # 176 切模式
MAV_RESULT_ACCEPTED = mavutil.mavlink.MAV_RESULT_ACCEPTED         # 0   命令成功
