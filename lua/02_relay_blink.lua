local RELAY_ID=0
local interval =5000
local state =false
local netx_toggle=millis()+5000

function update2()
    local now = millis()
    if now >= netx_toggle then
        state = not state
        if state then
            relay:on(RELAY_ID)
        else
            relay:off(RELAY_ID)
        end
        gcs:send_text(6,"Relay1="..(state and "ON" or "OFF"))
        netx_toggle = now +interval
    end
    return update2,50

end

return update2,50