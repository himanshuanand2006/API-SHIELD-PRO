-- Atomic Sliding Window Log Rate Limiter (Redis Lua)
-- KEYS[1] = sorted set key
-- ARGV[1] = max_requests
-- ARGV[2] = window_ms
-- ARGV[3] = now_ms
-- ARGV[4] = unique request member

local key = KEYS[1]
local max_requests = tonumber(ARGV[1])
local window_ms = tonumber(ARGV[2])
local now_ms = tonumber(ARGV[3])
local member = ARGV[4]

local window_start = now_ms - window_ms
redis.call('ZREMRANGEBYSCORE', key, '-inf', window_start)

local current_count = redis.call('ZCARD', key)
if current_count < max_requests then
    redis.call('ZADD', key, now_ms, member)
    redis.call('PEXPIRE', key, window_ms)
    local remaining = max_requests - (current_count + 1)
    return { 1, remaining, 0 }
else
    local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
    local retry_after = 1
    if oldest[2] ~= nil then
        local wait_ms = (tonumber(oldest[2]) + window_ms) - now_ms
        retry_after = math.max(1, math.ceil(wait_ms / 1000.0))
    end
    redis.call('PEXPIRE', key, window_ms)
    return { 0, 0, retry_after }
end
