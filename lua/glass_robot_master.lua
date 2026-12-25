--[[
    glass_robot_master.lua  —— 玻璃清洁机器人飞控端主控脚本（ArduRover 4.7.x）

    文件作用：
        手机 App 只负责发「意图」（CH5 气泵 / CH6 毛刷 / CH7 越障 / CH8 预吸附），
        真正的安全联锁全部由这份 Lua 在飞控内部执行：
          - CH5 气泵     ：电平控制（>1700 开，<1300 关，中间死区防抖）
          - CH6 毛刷     ：电平控制（同上）
          - CH7 越障     ：边沿触发，抬高吸盘、停泵停刷停风机，松开后恢复吸附
          - CH8 预吸附   ：边沿触发，风机开 3 秒后自动关（不依赖手机持续发命令）
          - 失联保护     ：最高优先级，RC 输入无效时强制保气泵、停其他

    为什么需要它：
        手机发的 RC_CHANNELS_OVERRIDE 只是把值写进飞控的 RC 通道系统，
        飞控并不知道 CH5~CH8 该驱动哪个继电器 / 风机。必须靠 Lua 把
        「通道值」翻译成「继电器动作 / PWM 输出」，风机才会真的转。

    部署：
        1) 参数 SCR_ENABLE=1，重启飞控
        2) 本文件放到飞控 SD 卡：/APM/scripts/glass_robot_master.lua
        3) 再重启，Mission Planner 的 Messages 栏应出现 "glass_robot_master loaded"

    继电器编号（relay:on/off 从 0 开始）：
        0 = 气泵    1 = 毛刷    2 = 吸盘抬高
--]]

-- ==================== 常量配置 ====================

-- 继电器索引（0 基，对应飞控参数 RELAY_PIN / RELAY2_PIN / RELAY3_PIN）
local PUMP, BRUSH, LIFT = 0, 1, 2

-- 通道判定阈值：大于 ON_TH 视为「开」，小于 OFF_TH 视为「关」，中间是死区
local ON_TH, OFF_TH = 1700, 1300

-- 风机的输出功能号：94=Scripting1，95=Scripting2
-- 需把对应的 SERVOx_FUNCTION 设为 94/95，否则 set_output_pwm 无输出
local FAN1, FAN2 = 94, 95

-- 预吸附风机工作时长（毫秒）
local PRE_ADSORB_MS = 3000

-- 风机开/关时的 PWM 值（接 ESC 的风机用 1900 开、1000 关）
local FAN_ON_PWM, FAN_OFF_PWM = 1900, 1000

-- ==================== 运行状态 ====================

local pump_on = false      -- 气泵当前意愿状态（电平保持用）
local brush_on = false     -- 毛刷当前意愿状态（电平保持用）
local fan_until = 0        -- 风机工作截止时间戳（0 表示未在计时）
local last_ch7, last_ch8 = false, false   -- 上一轮 CH7/CH8 状态（边沿检测用）

-- ==================== 工具函数 ====================

-- 设置某个继电器开/关
local function set_relay(idx, on)
  if on then
    relay:on(idx)
  else
    relay:off(idx)
  end
end

-- 同时开关两路风机（PWM 输出）
local function set_fans(on)
  local pwm = on and FAN_ON_PWM or FAN_OFF_PWM
  SRV_Channels:set_output_pwm(FAN1, pwm)
  SRV_Channels:set_output_pwm(FAN2, pwm)
end

-- ==================== 主循环（10Hz） ====================

local function update()
  local now = millis():toint()

  -- ---------- ① 失联保护：最高优先级，安全短路 ----------
  -- 收不到有效 RC 输入（手机断连）时，只保气泵，其余全停，直接返回
  if not rc:has_valid_input() then
    set_relay(PUMP, true)     -- 保命：气泵必须保持吸附，绝不能让机器人掉下来
    set_relay(BRUSH, false)   -- 毛刷停
    set_fans(false)           -- 风机停
    set_relay(LIFT, false)    -- 吸盘落下，保持吸附
    return update, 100
  end

  -- ---------- ② CH5 气泵（电平控制） ----------
  local ch5 = rc:get_pwm(5)
  if ch5 and ch5 > ON_TH then
    pump_on = true
  elseif ch5 and ch5 < OFF_TH then
    pump_on = false
  end
  -- 中间死区保持原状态，避免抖动
  set_relay(PUMP, pump_on)

  -- ---------- ③ CH6 毛刷（电平控制） ----------
  local ch6 = rc:get_pwm(6)
  if ch6 and ch6 > ON_TH then
    brush_on = true
  elseif ch6 and ch6 < OFF_TH then
    brush_on = false
  end
  set_relay(BRUSH, brush_on)

  -- ---------- ④ CH7 越障（边沿触发） ----------
  local c7 = rc:get_pwm(7)
  local ch7_now = (c7 and c7 > ON_TH) or false
  if ch7_now and not last_ch7 then
    -- 上升沿：进入越障，停泵停刷停风机，抬高吸盘
    set_relay(PUMP, false)
    set_relay(BRUSH, false)
    set_fans(false)
    set_relay(LIFT, true)
    gcs:send_text(6, "OBSTACLE: lift up")
  elseif not ch7_now and last_ch7 then
    -- 下降沿：越障结束，吸盘落下并恢复吸附
    set_relay(LIFT, false)
    set_relay(PUMP, true)
    gcs:send_text(6, "OBSTACLE: done, re-attach")
  end
  last_ch7 = ch7_now

  -- ---------- ⑤ CH8 预吸附（边沿触发 + 限时） ----------
  local c8 = rc:get_pwm(8)
  local ch8_now = (c8 and c8 > ON_TH) or false
  if ch8_now and not last_ch8 then
    -- 上升沿：风机开，并记录截止时间
    fan_until = now + PRE_ADSORB_MS
    set_fans(true)
    gcs:send_text(6, "PRE-ADSORB: fans on 3s")
  end
  last_ch8 = ch8_now

  -- 到点自动关风机（即使手机卡住也会自己停）
  if fan_until > 0 and now >= fan_until then
    set_fans(false)
    fan_until = 0
    gcs:send_text(6, "PRE-ADSORB: fans off")
  end

  -- 100ms 后再执行一次（10Hz）
  return update, 100
end

-- 脚本加载完成提示，方便在 MP 的 Messages 栏确认脚本已生效
gcs:send_text(6, "glass_robot_master loaded")

-- 注册主循环，首次 100ms 后开始执行
return update, 100
