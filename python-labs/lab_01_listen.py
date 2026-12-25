# -*- coding: utf-8 -*-
"""
实验 1：听飞控说话（只读监听脚本，安全等级最高）

文件作用：
    通过 TCP 连上飞控（ESP32 DroneBridge 的 192.168.2.1:5760），
    只「接收并打印」飞控发来的 MAVLink 消息，不发送任何控制指令。
    用来验证「链路是否通」，并学会解析三类核心消息：
      - HEARTBEAT   ：心跳 + 解锁状态 + 模式号
      - SYS_STATUS  ：电池电压
      - STATUSTEXT  ：飞控主动发来的文字

    对应《Pixhawk 6C 玻璃机器人完整教程》第 20 章 PC 端编程·实验 1。

运行：
    python lab_01_listen.py

前提：
    需要先有飞控数据源：真机 DroneBridge（TCP 5760），
    或用 SITL 仿真时把下面连接串改成 'udpin:0.0.0.0:14551'。
"""

from pymavlink import mavutil   # 导入 pymavlink 工具模块：收发、枚举常量都靠它


# ==================== 第一部分：建立连接并等第一条心跳 ====================

# 建立到飞控的 TCP 连接，返回链路句柄 master（后续所有收发都通过它）
master = mavutil.mavlink_connection('tcp:192.168.2.1:5760')

# 阻塞等待第一条心跳；返回值 hb 就是那条 HEARTBEAT 消息。
# 收不到心跳会一直卡在这里，所以它是「链路通不通」的最佳判据
hb = master.wait_heartbeat()

# 从收到的消息里读出飞控的 system id 并手动设为目标。
# pymavlink 2.4.x 必须手动设置，否则后面发的消息 target_system=0，飞控不理你
master.target_system = hb.get_srcSystem()

# 同上：读出并设置飞控的 component id（目标组件）
master.target_component = hb.get_srcComponent()

# 打印连接成功信息，确认读到了正确的 system / component
print(f"连上飞控 system={master.target_system} component={master.target_component}")


# ==================== 第二部分：死循环接收并分类打印消息 ====================

while True:
    # 阻塞接收下一条 MAVLink 消息（没有消息时在这里等待）
    msg = master.recv_match(blocking=True)

    # 极端情况：超时/无消息时返回 None，跳过本次循环继续等
    if msg is None:
        continue

    # 取消息类型名，如 'HEARTBEAT' / 'SYS_STATUS' / 'STATUSTEXT'
    name = msg.get_type()

    # 分支 1：心跳消息
    if name == 'HEARTBEAT':
        # base_mode 是位掩码，用 & 取出 SAFETY_ARMED 位（第 7 位 = 128）判断是否已解锁
        armed = bool(msg.base_mode & mavutil.mavlink.MAV_MODE_FLAG_SAFETY_ARMED)
        # 打印解锁状态和当前模式号（custom_mode）
        print(f"心跳: armed={armed} mode={msg.custom_mode}")

    # 分支 2：系统状态消息
    elif name == 'SYS_STATUS':
        # voltage_battery 单位是毫伏(mV)，除以 1000 转成伏特(V) 再打印
        print(f"电压={msg.voltage_battery/1000:.1f}V")

    # 分支 3：飞控主动发来的文字消息
    elif name == 'STATUSTEXT':
        # 打印飞控回报的文字（报错、提示都走这条）
        print(f"[飞控] {msg.text}")
