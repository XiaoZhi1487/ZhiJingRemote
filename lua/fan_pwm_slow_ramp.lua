-- fan_pwm_slow_ramp.lua
-- 涵道风机慢速长周期测试：低→高→保持→缓慢降→保持，周而复始，长时间运行
-- 同时内置「固定油门诊断模式」，用来区分脚本问题与电调/供电问题
--
-- 【存放】SD 卡 APM/scripts/fan_pwm_slow_ramp.lua
-- 【装车冲突】仅台架测试，装车时必须撤掉（避免与 auto_wash_fsm.lua 抢 94/95）
--
-- 【前置参数】（Mission Planner → Full Parameter List，改完重启）
--   SCR_ENABLE=1
--   SERVO2_FUNCTION=94      -- MAIN2 = Scripting1 = 风机1
--   SERVO4_FUNCTION=95      -- MAIN4 = Scripting2 = 风机2
--   SERVO2_MIN=1100  SERVO2_MAX=1940  SERVO2_TRIM=1500
--   SERVO4_MIN=1100  SERVO4_MAX=1940  SERVO4_TRIM=1500
--   BRD_SAFETY_DEFLT=0      -- 6C 无安全开关
--
-- 【建议先做诊断】
--   把下面 MODE 改成 "hold"、HOLD_PWM=1700，先固定输出跑 30 秒：
--     · 若 1700 能稳定转 → 电调与供电正常，再把 MODE 改回 "ramp" 跑慢速循环
--     · 若 1700 仍只叫不转 → 不是脚本问题，先校准电调行程 / 查电池电压 / 查供电电流
--   诊断时看 Messages 里的 read94/read95：若等于设定值但风机不转，就是电调/供电侧问题。

-- ============ 配置区 ============
local MODE        = "ramp"   -- "ramp"=慢速循环；"hold"=固定油门诊断
local HOLD_PWM    = 1700     -- MODE="hold" 时固定输出的 PWM
local TEST_BOTH   = true     -- true=两个风机同步测；false=只测风机1

local PWM_STOP    = 1500     -- 停转（天行者中位）
local PWM_LOW     = 1200     -- 循环下限
local PWM_HIGH    = 1600     -- 循环上限（不超电调 1940）
local KICK_PWM    = 1650     -- 启动驻留点：先跨过电调启动死区
local KICK_MS     = 3000     -- 在 KICK_PWM 停留 3 秒，让电调可靠启动

local STEP_PWM    = 100       -- 每步 10us
local STEP_MS     = 4000      -- 每 400ms 走一步（比旧版慢 6.7 倍）
local HIGH_HOLD_MS = 80000    -- 到达高速后保持 8 秒
local LOW_HOLD_MS  = 30000    -- 回到低速后保持 3 秒
local MAX_RUN_MIN  = 0       -- 0=无限循环长时间运行；>0 则到时自动停转

local REQUIRE_ARMED = true
local REQUIRE_RC    = false  -- 无遥控器台架测试保持 false
local HOLD_MODE   = 4        -- ArduRover HOLD
local LOG_EVERY_MS = 2000    -- 每 2 秒打印一次诊断
-- ==============================

local FAN1_FUNC, FAN2_FUNC = 94, 95
local ST_KICK, ST_UP, ST_HIGH, ST_DOWN, ST_LOW = 0, 1, 2, 3, 4
local stage, pwm = ST_KICK, PWM_LOW
local stage_since = millis():toint()
local started_at = stage_since
local last_step, last_log = stage_since, stage_since
local cycles = 0
local safety_logged = false

local function write_fans(v)
  SRV_Channels:set_output_pwm(FAN1_FUNC, v)
  if TEST_BOTH then
    SRV_Channels:set_output_pwm(FAN2_FUNC, v)
  end
end

local function stop_all()
  write_fans(PWM_STOP)
end

local function armed_ok()
  if not REQUIRE_ARMED then return true end
  return arming:is_armed() and not SRV_Channels:get_safety_state()
end

local function in_hold()
  local ok, mode = pcall(function() return vehicle:get_mode() end)
  return ok and mode == HOLD_MODE
end

local function enter(s, now)
  stage = s
  stage_since = now
  last_step = now
end

local function stage_name(s)
  if MODE == "hold" then return "HOLD" end
  if s == ST_KICK then return "KICK" end
  if s == ST_UP then return "UP" end
  if s == ST_HIGH then return "HIGH" end
  if s == ST_DOWN then return "DOWN" end
  return "LOW"
end

local function update()
  local now = millis():toint()

  -- 安全短路：未 ARM / HOLD / 无有效 RC → 立即停转，只提示一次不刷屏
  if not armed_ok() or in_hold() or (REQUIRE_RC and not rc:has_valid_input()) then
    stop_all()
    if not safety_logged then
      gcs:send_text(2, "FAN SLOW: SAFETY STOP (pwm=1500, check ARM / HOLD)")
      safety_logged = true
    end
    return update, 100
  end
  safety_logged = false

  -- 可选限时保护
  if MAX_RUN_MIN > 0 and (now - started_at) > MAX_RUN_MIN * 60000 then
    stop_all()
    gcs:send_text(6, "FAN SLOW: MAX_RUN_MIN reached, stopped")
    return update, 1000
  end

  -- 固定油门诊断模式：持续输出同一个 PWM（每 50ms 刷新保活）
  if MODE == "hold" then
    write_fans(HOLD_PWM)
    if (now - last_log) >= LOG_EVERY_MS then
      last_log = now
      local r1 = SRV_Channels:get_output_pwm(FAN1_FUNC) or 0
      local r2 = SRV_Channels:get_output_pwm(FAN2_FUNC) or 0
      gcs:send_text(6, string.format("FAN HOLD pwm=%d read94=%d read95=%d armed=%d",
        HOLD_PWM, r1, r2, armed_ok() and 1 or 0))
    end
    return update, 50
  end

  -- 慢速循环模式：每 50ms 都重写当前 pwm，保证输出不断
  local elapsed = now - stage_since
  if stage == ST_KICK then
    pwm = KICK_PWM
    if elapsed >= KICK_MS then
      pwm = PWM_LOW
      enter(ST_UP, now)
    end

  elseif stage == ST_UP then
    if (now - last_step) >= STEP_MS then
      last_step = now
      pwm = math.min(PWM_HIGH, pwm + STEP_PWM)
      if pwm >= PWM_HIGH then enter(ST_HIGH, now) end
    end

  elseif stage == ST_HIGH then
    pwm = PWM_HIGH
    if elapsed >= HIGH_HOLD_MS then
      enter(ST_DOWN, now)
    end

  elseif stage == ST_DOWN then
    if (now - last_step) >= STEP_MS then
      last_step = now
      pwm = math.max(PWM_LOW, pwm - STEP_PWM)
      if pwm <= PWM_LOW then
        enter(ST_LOW, now)
        cycles = cycles + 1
      end
    end

  elseif stage == ST_LOW then
    pwm = PWM_LOW
    if elapsed >= LOW_HOLD_MS then
      enter(ST_KICK, now)
    end
  end

  write_fans(pwm)

  if (now - last_log) >= LOG_EVERY_MS then
    last_log = now
    local r1 = SRV_Channels:get_output_pwm(FAN1_FUNC) or 0
    local r2 = SRV_Channels:get_output_pwm(FAN2_FUNC) or 0
    gcs:send_text(6, string.format("FAN SLOW pwm=%d %s read94=%d read95=%d cyc=%d",
      pwm, stage_name(stage), r1, r2, cycles))
  end

  return update, 50
end

stop_all()
gcs:send_text(6, string.format("FAN SLOW loaded: mode=%s both=%s range=%d~%d kick=%d/%dms step=%d/%dms",
  MODE, tostring(TEST_BOTH), PWM_LOW, PWM_HIGH, KICK_PWM, KICK_MS, STEP_PWM, STEP_MS))
return update, 100
