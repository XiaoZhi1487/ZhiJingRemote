-- mg6012_diff_driver.lua
-- 用途：把 ArduPilot Rover 的左右虚拟轮油门（ThrottleLeft=73 / ThrottleRight=74）
--       翻译成两台 MG6012 的 0xA2 速度闭环 CAN 帧。
-- 放到 SD 卡：APM/scripts/mg6012_diff_driver.lua
-- 前置参数：SCR_ENABLE=1, CAN_P1_DRIVER=1, CAN_D1_PROTOCOL=10, CAN_P1_BITRATE=1000000
--           SERVO1_FUNCTION=73, SERVO3_FUNCTION=74
--           SERVO1/3 MIN=1000, TRIM=1500, MAX=2000（按实测确认）
--
-- 安全：未解锁 → 两台电机停；Rover 失联时油门回中 → 速度 0；斜率限制防止猛冲。
-- 【官方 V2.36 更正】A2 帧 D2-D3 是 iq 转矩电流限制（int16，MG ±33A，2048=33A）。
--   此前填 0 会把力矩上限锁成 0，电机发热却不转。IQ_LIMIT 默认 1024≈16A，确认可转后再调大。

local IQ_LIMIT = 1024              -- 转矩电流限制：1024≈16A，2048≈33A（满量程）；不要填 0

local LEFT_ID, RIGHT_ID = 1, 2
local LEFT_FUNC, RIGHT_FUNC = 73, 74
local PWM_NEUTRAL, PWM_SPAN = 1500, 500
local MAX_DPS = 120              -- 玻璃机器人室内低速上限，按需调
local MAX_STEP_PER_TICK = 3      -- 每 50ms 最多变化 3 dps → 60 dps/s
local RATE_MS = 50
local REQUIRE_ARMED = true

local CMD_STOP, CMD_RUN, CMD_STATUS, CMD_SPEED = 0x81, 0x88, 0x9C, 0xA2

local dev = CAN:get_device(25)
if not dev then
  gcs:send_text(3, "MG6012 DIFF: CAN device nil. Check params and reboot.")
  return
end

local function send_simple(motor_id, cmd)
  local f = CANFrame()
  f:id(0x140 + motor_id)
  f:dlc(8)
  for i = 0, 7 do f:data(i, 0) end
  f:data(0, cmd)
  return dev:write_frame(f, 1000)
end

local function speed_to_bytes(dps)
  local raw = math.floor(dps * 100 + 0.5)   -- 0.01 dps/LSB
  if raw < 0 then raw = raw + 0x100000000 end
  return raw & 0xFF, (raw >> 8) & 0xFF, (raw >> 16) & 0xFF, (raw >> 24) & 0xFF
end

local function send_speed(motor_id, dps)
  local b0, b1, b2, b3 = speed_to_bytes(dps)
  local f = CANFrame()
  f:id(0x140 + motor_id)
  f:dlc(8)
  f:data(0, CMD_SPEED)
  f:data(1, 0)
  f:data(2, IQ_LIMIT & 0xFF); f:data(3, (IQ_LIMIT >> 8) & 0xFF)  -- D2-D3 = iq 力矩限制（官方 V2.36）
  f:data(4, b0); f:data(5, b1); f:data(6, b2); f:data(7, b3)
  return dev:write_frame(f, 1000)
end

local function pwm_to_dps(pwm)
  local p = pwm or PWM_NEUTRAL
  local v = (p - PWM_NEUTRAL) / PWM_SPAN * MAX_DPS
  if v > MAX_DPS then v = MAX_DPS end
  if v < -MAX_DPS then v = -MAX_DPS end
  return v
end

local function slew(cur, target)
  local d = target - cur
  if d > MAX_STEP_PER_TICK then return cur + MAX_STEP_PER_TICK end
  if d < -MAX_STEP_PER_TICK then return cur - MAX_STEP_PER_TICK end
  return target
end

local function to_i16(lo, hi)
  local v = lo + hi * 256
  if v >= 0x8000 then v = v - 0x10000 end
  return v
end

local left_dps, right_dps = 0, 0
local initialized = false
local tick = 0

local function update()
  -- 真正的“解锁”= 飞控已 ARM，且安全开关/PWM 输出已使能
  -- 注意：SRV_Channels:get_safety_state() 只表示安全开关状态，不等于 Arm 状态
  local armed = arming:is_armed() and not SRV_Channels:get_safety_state()

  if not initialized then
    send_simple(LEFT_ID, CMD_RUN)
    send_simple(RIGHT_ID, CMD_RUN)
    initialized = true
    gcs:send_text(6, "MG6012 DIFF: RUN sent to ID1/ID2")
  end

  local tl, tr = 0, 0
  if armed then
    tl = pwm_to_dps(SRV_Channels:get_output_pwm(LEFT_FUNC))
    tr = pwm_to_dps(SRV_Channels:get_output_pwm(RIGHT_FUNC))
  end
  -- 未解锁或 Rover 失联油门回中时，tl/tr 都是 0

  left_dps  = slew(left_dps, tl)
  right_dps = slew(right_dps, tr)

  if math.abs(left_dps) < 0.5 then
    send_simple(LEFT_ID, CMD_STOP)
  else
    send_speed(LEFT_ID, left_dps)
  end

  if math.abs(right_dps) < 0.5 then
    send_simple(RIGHT_ID, CMD_STOP)
  else
    send_speed(RIGHT_ID, right_dps)
  end

  -- 每 500ms 打印一次反馈，避免刷屏
  local f = dev:read_frame()
  while f do
    local id = f:id():toint()
    if f:data(0) == CMD_STATUS then
      local spd = to_i16(f:data(4), f:data(5))
      local temp = f:data(1)
      gcs:send_text(7, string.format("MG6012 FB id=0x%03X T=%d spd=%d", id, temp, spd))
    end
    f = dev:read_frame()
  end

  tick = tick + 1
  if tick % 10 == 0 then
    gcs:send_text(7, string.format("MG6012 CMD L=%.1f R=%.1f dps armed=%s",
      left_dps, right_dps, tostring(armed)))
  end

  return update, RATE_MS
end

gcs:send_text(6, "MG6012 DIFF driver loaded. REQUIRE_ARMED=" .. tostring(REQUIRE_ARMED))
return update, RATE_MS
