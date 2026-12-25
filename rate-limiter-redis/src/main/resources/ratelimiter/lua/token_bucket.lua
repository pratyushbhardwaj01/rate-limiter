-- Token bucket.
-- KEYS[1]  hash {tokens, ts}
-- ARGV[1]  capacity          (tokens)
-- ARGV[2]  refill tokens     (added per refill period)
-- ARGV[3]  refill period     (microseconds)
-- ARGV[4]  permits requested
-- Returns  {allowed (0/1), remaining, retryAfterMicros, resetMicros}
-- Uses the Redis server clock so app-server clock skew cannot affect limits. Large numbers are written with
-- string.format because Redis converts Lua numbers to strings with only 14 significant digits.
local capacity = tonumber(ARGV[1])
local rate = tonumber(ARGV[2]) / tonumber(ARGV[3])   -- tokens per microsecond
local permits = tonumber(ARGV[4])

local t = redis.call('TIME')
local now = tonumber(t[1]) * 1000000 + tonumber(t[2])

local state = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(state[1])
local ts = tonumber(state[2])
if tokens == nil or ts == nil then
  tokens = capacity
  ts = now
end

-- Lazy refill: add what accumulated since the last call, never above capacity.
tokens = math.min(capacity, tokens + math.max(0, now - ts) * rate)

local allowed = 0
local retry_after = 0
if tokens + 1e-9 >= permits then
  tokens = math.max(0, tokens - permits)
  allowed = 1
else
  retry_after = math.ceil((permits - tokens) / rate)
end

local reset = math.ceil((capacity - tokens) / rate)  -- until the bucket is full again

redis.call('HSET', KEYS[1], 'tokens', string.format('%.17g', tokens), 'ts', string.format('%d', now))
redis.call('PEXPIRE', KEYS[1], math.ceil(reset / 1000) + 1000)

return {allowed, math.floor(tokens + 1e-9), retry_after, reset}
