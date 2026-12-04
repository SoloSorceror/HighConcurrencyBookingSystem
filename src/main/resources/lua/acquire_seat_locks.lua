-- KEYS[1]: user hold key, e.g., "hold:user:7:show:10"
-- KEYS[2..#KEYS]: sorted list of seat lock keys, e.g., ["seat:lock:10:42", "seat:lock:10:43"]
-- ARGV[1]: lock owner token (e.g., "userId:holdIdempotencyKey")
-- ARGV[2]: TTL in seconds (e.g., "420")

local userHoldVal = redis.call('GET', KEYS[1])
if userHoldVal and userHoldVal ~= ARGV[1] then
    return -1
end

for i = 2, #KEYS do
    local seatVal = redis.call('GET', KEYS[i])
    if seatVal and seatVal ~= ARGV[1] then
        return 0
    end
end

for i = 1, #KEYS do
    if redis.call('GET', KEYS[i]) ~= ARGV[1] then
        redis.call('SET', KEYS[i], ARGV[1], 'EX', tonumber(ARGV[2]))
    end
end

return 1
