-- Atomic Token Bucket Rate Limiter (Redis Lua)
-- KEYS[1] = bucket hash key (e.g., apishield:rl:tb:keyPrefix:/api/orders)
-- ARGV[1] = capacity (burstCapacity)
-- ARGV[2] = refill_rate (tokens per second)
-- ARGV[3] = now_ms (epoch milliseconds)
-- ARGV[4] = requested (tokens requested, default 1)

local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local refill_rate = tonumber(ARGV[2])
local now_ms = tonumber(ARGV[3])
local requested = tonumber(ARGV[4])

local data = redis.call('HMGET', key, 'tokens', 'ts')
local tokens = tonumber(data[1])
local last_ts = tonumber(data[2])

if tokens == nil or last_ts == nil then
    tokens = capacity
    last_ts = now_ms
end

local elapsed_sec = math.max(0, (now_ms - last_ts) / 1000.0)
tokens = math.min(capacity, tokens + (elapsed_sec * refill_rate))

local allowed = 0
local retry_after = 0

if tokens >= requested then
    tokens = tokens - requested
    allowed = 1
else
    local deficit = requested - tokens
    retry_after = math.ceil(deficit / refill_rate)
end

redis.call('HSET', key, 'tokens', tokens, 'ts', now_ms)
local ttl = math.ceil((capacity / refill_rate) * 2)
redis.call('EXPIRE', key, math.max(60, ttl))

return { allowed, math.floor(tokens), retry_after }
