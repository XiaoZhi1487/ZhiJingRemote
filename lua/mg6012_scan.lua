-- mg6012_scan.lua
-- 用途：只读扫描 MG6012 CAN 总线，发 0x9C 读状态，不发送任何运动命令。
-- 放到 SD 卡：APM/scripts/mg6012_scan.lua
-- 前置参数：SCR_ENABLE=1, CAN_P1_DRIVER=1, CAN_D1_PROTOCOL=10, CAN_P1_BITRATE=1000000
--
-- 重要：0x9C 是 D0 命令字；CAN ID = 0x140 + motor_id（ID1=0x141, ID2=0x142）。
--       回复 ID 按 LingKong V2.35 也是 0x140+ID；若抓到 0x240+ID，以实物为准。

local SCAN_ID1 = true
local SCAN_ID2 = true
local QUERY_MS = 500

local dev = CAN:get_device(25)
if not dev then
  gcs:send_text(3, "MG6012 SCAN: CAN device nil. Check params and reboot.")
  return
end

local CMD_STATUS = 0x9C
local ids = {}
if SCAN_ID1 then ids[#ids + 1] = 1 end
if SCAN_ID2 then ids[#ids + 1] = 2 end

local function send_status_query(motor_id)
  local f = CANFrame()
  f:id(0x140 + motor_id)          -- 标准数据帧 CAN ID
  f:dlc(8)
  for i = 0, 7 do f:data(i, 0) end
  f:data(0, CMD_STATUS)          -- D0 = 0x9C
  local ok = dev:write_frame(f, 1000)
  if not ok then
    gcs:send_text(4, "MG6012 SCAN: CAN write failed for ID" .. tostring(motor_id))
  end
end

local function to_i16(lo, hi)
  local v = lo + hi * 256
  if v >= 0x8000 then v = v - 0x10000 end
  return v
end

local function print_frame(f)
  local id = f:id():toint()
  local d0 = f:data(0)
  local d = {}
  for i = 0, 7 do d[i] = f:data(i) end

  if d0 == CMD_STATUS then
    local temp  = d[1]
    local iq    = to_i16(d[2], d[3])
    local speed = to_i16(d[4], d[5])
    local enc   = d[6] + d[7] * 256
    gcs:send_text(6, string.format(
      "MG6012 RX id=0x%03X T=%d iq=%d spd=%d enc=%d",
      id, temp, iq, speed, enc))
  else
    gcs:send_text(7, string.format(
      "MG6012 RX id=0x%03X d=%02X %02X %02X %02X %02X %02X %02X %02X",
      id, d[0], d[1], d[2], d[3], d[4], d[5], d[6], d[7]))
  end
end

local tick = 0
local function update()
  -- 非阻塞读空接收缓冲区
  local f = dev:read_frame()
  local count = 0
  while f and count < 30 do
    print_frame(f)
    f = dev:read_frame()
    count = count + 1
  end

  -- 周期发 0x9C 读状态；不发送 0xA2，电机不会转
  for _, mid in ipairs(ids) do
    send_status_query(mid)
  end

  tick = tick + 1
  if tick == 10 then
    gcs:send_text(6, "MG6012 SCAN running. No motion commands will be sent.")
  end
  return update, QUERY_MS
end

gcs:send_text(6, "MG6012 SCAN loaded: sending 0x9C only.")
return update, 500
