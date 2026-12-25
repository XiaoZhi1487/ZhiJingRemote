-- mg6012_diff_bench.lua
-- 用途：无遥控器、无 Joystick 时，用 SCR_USER1/SCR_USER2 直接给左右 MG6012 下发目标转速。
--       这是"双电机协同台架脚本"，不是最终装车差速脚本。
--
-- 放到 SD 卡：APM/scripts/mg6012_diff_bench.lua
-- 前置参数：SCR_ENABLE=1
--           CAN_P1_DRIVER=1, CAN_D1_PROTOCOL=10, CAN_P1_BITRATE=1000000
--           BRD_SAFETY_DEFLT=0
-- 操作方式：Mission Planner → CONFIG → Full Parameter List
--           SCR_USER1 = 左电机目标 dps（例如 40）
--           SCR_USER2 = 右电机目标 dps（例如 40）
--           写完参数后点 Write，再点 Refresh；脚本每 50ms 自动读取。
--
-- 安全：默认 ENABLE_BENCH=false，确认扫描/单电机都正常后才改 true。
--       REQUIRE_ARMED=true 时必须先在 MP → Actions → Arm/Disarm 解锁。
--       测试前架空轮子，MAX_DPS 先用 40~60，不要直接上 120。

local ENABLE_BENCH  = false
local REQUIRE_ARMED = true
local MAX_DPS       = 120
local IQ_LIMIT      = 1024
local RATE_MS       = 50
local MAX_STEP      = 3

local LEFT_ID, RIGHT_ID = 1, 2
local CMD_STOP, CMD_RUN, CMD_STATUS, CMD_SPEED = 0x81, 0x88, 0x9C, 0xA2

local dev = CAN:get_device(25)
if not dev then
    gcs:send_text(3, "MG6012 BENCH: CAN device nil. Check params and reboot.")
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
    local raw = math.floor(dps * 100 + 0.5)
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
    f:data(2, IQ_LIMIT & 0xFF)
    f:data(3, (IQ_LIMIT >> 8) & 0xFF)
    f:data(4, b0)
    f:data(5, b1)
    f:data(6, b2)
    f:data(7, b3)
    return dev:write_frame(f, 1000)
end

local function clamp(v, lo, hi)
    if v < lo then return lo end
    if v > hi then return hi end
    return v
end

local function to_i16(lo, hi)
    local v = lo + hi * 256
    if v >= 0x8000 then v = v - 0x10000 end
    return v
end

local function get_target(name)
    local v = param:get(name)
    if v == nil then return 0 end
    return clamp(v, -MAX_DPS, MAX_DPS)
end

local function slew(cur, target)
    local d = target - cur
    if d > MAX_STEP then return cur + MAX_STEP end
    if d < -MAX_STEP then return cur - MAX_STEP end
    return target
end

local left_dps, right_dps = 0, 0
local initialized = false
local tick = 0

local function update()
    -- 真正的“解锁”= 飞控已 ARM，且安全开关/PWM 输出已使能
    local armed = arming:is_armed() and not SRV_Channels:get_safety_state()
    local allow = ENABLE_BENCH and (armed or not REQUIRE_ARMED)

    if not initialized then
        send_simple(LEFT_ID, CMD_RUN)
        send_simple(RIGHT_ID, CMD_RUN)
        initialized = true
        gcs:send_text(6, "MG6012 BENCH: RUN sent to ID1/ID2")
    end

    local tl, tr = 0, 0
    if allow then
        tl = get_target("SCR_USER1")
        tr = get_target("SCR_USER2")
    end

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

    local f = dev:read_frame()
    while f do
        if f:data(0) == CMD_STATUS then
            local spd = to_i16(f:data(4), f:data(5))
            gcs:send_text(7, string.format("MG6012 BENCH FB id=0x%03X spd=%d dps(raw)",
                f:id():toint(), spd))
        end
        f = dev:read_frame()
    end

    tick = tick + 1
    if tick % 20 == 0 then
        gcs:send_text(6, string.format(
            "MG6012 BENCH L=%.1f R=%.1f dps allow=%s armed=%s",
            left_dps, right_dps, tostring(allow), tostring(armed)))
    end

    return update, RATE_MS
end

gcs:send_text(6, "MG6012 BENCH loaded. ENABLE_BENCH=" .. tostring(ENABLE_BENCH))
return update, RATE_MS
