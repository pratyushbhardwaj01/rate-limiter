-- Leaky bucket (meter / drop mode).
-- KEYS[1]  hash {water, ts}
-- ARGV[1]  capacity          (units of water the bucket holds)
-- ARGV[2]  leak amount       (units drained per leak period)
-- ARGV[3]  leak period       (microseconds)
-- ARGV[4]  permits requested (units of water this request adds)
-- Returns  {allowed (0/1), remaining, retryAfterMicros, resetMicros}
local capacity = tonumber(ARGV[1])
local rate = tonumber(ARGV[2]) / tonumber(ARGV[3])   -- units leaked per microsecond
local permits = tonumber(ARGV[4])

local t = redis.call('TIME')
local now = tonumber(t[1]) * 1000000 + tonumber(t[2])

local state = redis.call('HMGET', KEYS[1], 'water', 'ts')
local water = tonumber(state[1]) or 0
local ts = tonumber(state[2]) or now

-- Leak whatever drained since the last call.
water = math.max(0, water - math.max(0, now - ts) * rate)

local allowed = 0
local retry_after = 0
if water + permits <= capacity + 1e-9 then
  water = water + permits
  allowed = 1
else
  retry_after = math.ceil((water + permits - capacity) / rate)
end

local reset = math.ceil(water / rate)  -- until the bucket is empty

redis.call('HSET', KEYS[1], 'water', string.format('%.17g', water), 'ts', string.format('%d', now))
redis.call('PEXPIRE', KEYS[1], math.ceil(reset / 1000) + 1000)

return {allowed, math.max(0, math.floor(capacity - water + 1e-9)), retry_after, reset}
