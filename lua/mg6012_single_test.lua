-- mg6012_single_test.lua
-- 用途：单台 MG6012 低速正反转限时试转（必须空载！）
-- 放到 SD 卡：APM/scripts/mg6012_single_test.lua
-- 前置参数：SCR_ENABLE=1, CAN_P1_DRIVER=1, CAN_D1_PROTOCOL=10, CAN_P1_BITRATE=1000000
--
-- 【安全】默认 ENABLE_MOTOR_TEST=false，先跑扫描脚本确认 0x9C 有回复后再改 true。
--         RUN_MS=2000 到时自动发 0x81 停转。DIRECTION=1 正转，-1 反转。
-- 【官方 V2.36 更正】A2 帧 D2-D3 是 iq 转矩电流限制（MG ±33A，2048=33A）；填 0 会力矩锁死不转。

local IQ_LIMIT          = 1024    -- 力矩限制：1024≈16A，不要填 0

local MOTOR_ID          = 2
local ENABLE_MOTOR_TEST = true   -- 确认通信正常后改为 true
local DIRECTION         = 1       -- 1 或 -1
local TEST_DPS          = 30      -- 30°/s，低速空载
local RUN_MS            = 200000    -- 单次运行 2 秒后自动停
local REQUIRE_ARMED     = false   -- 台架测试可 false；装车后必须改 true
local QUERY_MS          = 100

local CMD_OFF, CMD_STOP, CMD_RUN = 0x80, 0x81, 0x88
local CMD_STATUS, CMD_SPEED = 0x9C, 0xA2
local CAN_ID = 0x140 + MOTOR_ID

local dev = CAN:get_device(25)
if not dev then
  gcs:send_text(3, "MG6012 TEST: CAN device nil. Check params and reboot.")
  return
end

local function send_simple(cmd)
  local f = CANFrame()
  f:id(CAN_ID)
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

local function send_speed(dps)
  local b0, b1, b2, b3 = speed_to_bytes(dps)
  local f = CANFrame()
  f:id(CAN_ID)
  f:dlc(8)
  f:data(0, CMD_SPEED)
  f:data(1, 0)
  f:data(2, IQ_LIMIT & 0xFF); f:data(3, (IQ_LIMIT >> 8) & 0xFF)  -- D2-D3 = iq 力矩限制（官方 V2.36）
  f:data(4, b0); f:data(5, b1); f:data(6, b2); f:data(7, b3)
  return dev:write_frame(f, 1000)
end

local function to_i16(lo, hi)
  local v = lo + hi * 256
  if v >= 0x8000 then v = v - 0x10000 end
  return v
end

local state = 0       -- 0=待机, 1=运行, 2=已自动停止
local stop_at = 0
local tick = 0

local function update()
  local now = millis():toint()
  local armed = not SRV_Channels:get_safety_state()
  local allow = ENABLE_MOTOR_TEST and (armed or not REQUIRE_ARMED)

  -- 每周期读状态，便于确认通信
  send_simple(CMD_STATUS)

  local f = dev:read_frame()
  while f do
    local id = f:id():toint()
    if id == CAN_ID and f:data(0) == CMD_STATUS then
      local temp  = f:data(1)
      local speed = to_i16(f:data(4), f:data(5))
      gcs:send_text(7, string.format("MG6012 TEST fb: T=%d spd=%d", temp, speed))
    end
    f = dev:read_frame()
  end

  if not allow then
    if state ~= 0 then
      send_simple(CMD_STOP)
      state = 0
      gcs:send_text(6, "MG6012 TEST: stopped (enable=false or disarmed)")
    else
      send_simple(CMD_STOP)
    end
    return update, QUERY_MS
  end

  if state == 0 then
    send_simple(CMD_RUN)          -- 0x88，明确进入运行态
    stop_at = now + RUN_MS
    state = 1
    gcs:send_text(6, string.format("MG6012 TEST RUN %.0f dps for %.1fs",
      DIRECTION * TEST_DPS, RUN_MS / 1000))
  elseif state == 1 then
    send_speed(DIRECTION * TEST_DPS)
    if now >= stop_at then
      send_simple(CMD_STOP)       -- 0x81 停转，保持运行态
      state = 2
      gcs:send_text(6, "MG6012 TEST: time up, motor stopped.")
    end
  else
    send_simple(CMD_STOP)
  end

  tick = tick + 1
  return update, QUERY_MS
end

gcs:send_text(6, "MG6012 TEST loaded. ENABLE_MOTOR_TEST=" .. tostring(ENABLE_MOTOR_TEST))
return update, QUERY_MS
