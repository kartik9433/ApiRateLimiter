local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local interval = tonumber(ARGV[2])
local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)

local state = redis.call('HMGET', key, 'remaining', 'refill_at', 'capacity')
local remaining = tonumber(state[1])
local refill_at = tonumber(state[2])
local previous_capacity = tonumber(state[3])

if not remaining or now >= refill_at then
    remaining = capacity
    refill_at = now + interval
elseif capacity ~= previous_capacity then
    local consumed = previous_capacity - remaining
    remaining = math.max(0, capacity - consumed)
end

local allowed = 0
local retry_after = 0
if remaining > 0 then
    allowed = 1
    remaining = remaining - 1
else
    retry_after = math.ceil((refill_at - now) / 1000)
end

redis.call('HSET', key, 'remaining', remaining, 'refill_at', refill_at, 'capacity', capacity)
redis.call('PEXPIRE', key, math.max(interval, refill_at - now))
return {allowed, remaining, retry_after}
