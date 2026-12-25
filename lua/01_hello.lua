local counter=0

function update()
    counter = counter+1
    gcs:send_text(6,"Lua Hello #"..tostring(counter))
    return update,1000
end

return update,1000