-- Sliding window counter (approximate).
-- KEYS[1]  hash {w = current window index, c = current window count, p = previous window count}
--          (a single key so the script stays Redis-Cluster safe while the window index is computed from TIME)
-- ARGV[1]  limit             (requests per window)
-- ARGV[2]  window            (microseconds)
-- ARGV[3]  permits requested
-- Returns  {allowed (0/1), remaining, retryAfterMicros, resetMicros}
-- estimate = previous * (share of the previous window still inside the rolling window) + current
local limit = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local permits = tonumber(ARGV[3])

local t = redis.call('TIME')
local now = tonumber(t[1]) * 1000000 + tonumber(t[2])
local index = math.floor(now / window)

local state = redis.call('HMGET', KEYS[1], 'w', 'c', 'p')
local w = tonumber(state[1])
local curr = tonumber(state[2]) or 0
local prev = tonumber(state[3]) or 0

if w == nil then
  curr, prev = 0, 0
elseif index == w + 1 then
  prev, curr = curr, 0          -- rolled into the next window
elseif index > w + 1 then
  prev, curr = 0, 0             -- idle for more than a whole window
end

local elapsed = now - index * window          -- time into the current window
local window_end = window - elapsed           -- time until the current window ends
local weight = 1 - elapsed / window
local estimate = prev * weight + curr

local allowed = 0
local retry_after = 0
if estimate + permits <= limit + 1e-9 then
  curr = curr + permits
  estimate = estimate + permits
  allowed = 1
else
  local room = limit - permits                 -- the estimate must drop to this level
  if curr <= room then
    -- Still in this window: wait until the previous window's weighted share is small enough.
    local x = window * (1 - (room - curr) / prev)   -- prev > 0 here, otherwise we would have been allowed
    retry_after = math.ceil(x - elapsed)
  else
    -- Not possible in this window; in the next one the current count becomes the weighted previous count.
    retry_after = math.ceil(window_end + window * (1 - room / curr))
  end
  retry_after = math.max(1, retry_after)
end

-- Fully reset once neither the current nor previous window holds requests (end of the next window).
local reset = 0
if curr > 0 then
  reset = window_end + window
elseif prev > 0 then
  reset = window_end
end

redis.call('HSET', KEYS[1], 'w', string.format('%d', index), 'c', string.format('%d', curr),
  'p', string.format('%d', prev))
redis.call('PEXPIRE', KEYS[1], math.ceil(2 * window / 1000) + 1000)

return {allowed, math.max(0, math.floor(limit - estimate + 1e-9)), retry_after, reset}
