-- KEYS: [userHoldKey, ...sortedSeatKeys]
-- ARGV[1]: expected lock owner token ("{userId}:{holdIdempotencyKey}")

local released = 0
for i = 1, #KEYS do
    if redis.call('GET', KEYS[i]) == ARGV[1] then
        redis.call('DEL', KEYS[i])
        released = released + 1
    end
end

return released
