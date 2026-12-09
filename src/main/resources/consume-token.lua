local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local interval = tonumber(ARGV[2])
local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)

local state = redis.call('HMGET', key, 'consumed', 'refill_at')
local consumed = tonumber(state[1])
local refill_at = tonumber(state[2])

if not consumed or now >= refill_at then
    consumed = 0
    refill_at = now + interval
end

local allowed = 0
local retry_after = 0
if consumed < capacity then
    allowed = 1
    consumed = consumed + 1
else
    retry_after = math.ceil((refill_at - now) / 1000)
end

local remaining = math.max(0, capacity - consumed)
redis.call('HSET', key, 'consumed', consumed, 'refill_at', refill_at)
redis.call('PEXPIRE', key, math.max(interval, refill_at - now))
return {allowed, remaining, retry_after}
