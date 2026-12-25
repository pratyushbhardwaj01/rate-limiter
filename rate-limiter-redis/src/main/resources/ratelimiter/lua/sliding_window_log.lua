-- Sliding window log (exact).
-- KEYS[1]  sorted set: score = request time (microseconds), member = unique request id
-- ARGV[1]  limit             (requests per window)
-- ARGV[2]  window            (microseconds)
-- ARGV[3]  permits requested
-- ARGV[4]  unique request id (members must be unique even within the same microsecond)
-- Returns  {allowed (0/1), remaining, retryAfterMicros, resetMicros}
local limit = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local permits = tonumber(ARGV[3])
local request_id = ARGV[4]

local t = redis.call('TIME')
local now = tonumber(t[1]) * 1000000 + tonumber(t[2])

-- The window is (now - window, now]: drop everything at or before its start.
redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', string.format('%d', now - window))
local count = redis.call('ZCARD', KEYS[1])

local allowed = 0
local retry_after = 0
if count + permits <= limit then
  local score = string.format('%d', now)
  for i = 1, permits do
    redis.call('ZADD', KEYS[1], score, request_id .. ':' .. i)
  end
  count = count + permits
  allowed = 1
else
  -- Wait until enough of the oldest entries leave the window to make room for this request.
  local index = count + permits - limit - 1
  local entry = redis.call('ZRANGE', KEYS[1], index, index, 'WITHSCORES')
  retry_after = math.max(1, tonumber(entry[2]) + window - now)
end

local reset = 0
if count > 0 then
  local newest = redis.call('ZRANGE', KEYS[1], -1, -1, 'WITHSCORES')
  reset = math.max(0, tonumber(newest[2]) + window - now)
  redis.call('PEXPIRE', KEYS[1], math.ceil(window / 1000) + 1000)
end

return {allowed, math.max(0, limit - count), retry_after, reset}
