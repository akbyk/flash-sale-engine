-- One round of the admission loop: lets the next buyers in, as many as the pace and the stock allow.
-- The script itself works out how many. If Java did, two loops running at once would both see the same
-- free places and let in twice as many buyers.
--
-- KEYS[1] state                     fs:wr:{saleId}:state
-- KEYS[2] line                      fs:wr:{saleId}:queue
-- KEYS[3] unused admissions zset    fs:wr:{saleId}:unused   (buyerId, scored by expiry)
-- KEYS[4] admission loop            fs:wr:{saleId}:loop
-- KEYS[5] admission prefix          fs:wr:{saleId}:admitted:   (the buyers are only known from the line)
-- KEYS[6] count per second prefix   fs:wr:{saleId}:recent:
-- ARGV: nowMs, soldOut (1 or 0), allUnitsHeld (1 or 0), places, buyersPerSecond, maxCredit, expiresAtMs,
--       number of jtis, the jtis, the buyers who have reserved
--
-- places is how many buyers may have an unused admission at the same time.
--
-- Returns {'SALE_NOT_FOUND'}, {'SALE_ENDED'}, {'SOLD_OUT'} or {'ADMITTED', count}.

local state = redis.call('GET', KEYS[1])
if not state then return {'SALE_NOT_FOUND'} end
if state ~= 'OPEN' then return {'SALE_ENDED'} end
if ARGV[2] == '1' then
  redis.call('SET', KEYS[1], 'SOLD_OUT')
  return {'SOLD_OUT'}
end

local now, places, rate = tonumber(ARGV[1]), tonumber(ARGV[4]), tonumber(ARGV[5])
local maxCredit, jtis = tonumber(ARGV[6]), tonumber(ARGV[8])

-- An admission no longer counts once its buyer has reserved, or its time is up.
for i = 9 + jtis, #ARGV do
  redis.call('ZREM', KEYS[3], ARGV[i])
end
redis.call('ZREMRANGEBYSCORE', KEYS[3], '-inf', ARGV[1])

-- The pace: every millisecond earns 'rate' credits, and one buyer costs 1000. This keeps the pace exact
-- even when rounds come late. The limit stops a long pause from ending in a rush.
local loop = redis.call('HMGET', KEYS[4], 'credit', 'creditAt')
local credit, creditAt = maxCredit, now
if loop[1] then
  creditAt = math.max(now, tonumber(loop[2]))
  credit = math.min(maxCredit, tonumber(loop[1]) + (creditAt - tonumber(loop[2])) * rate)
end

local free = math.max(0, places - redis.call('ZCARD', KEYS[3]))
local allowed = math.min(math.floor(credit / 1000), free, jtis)

local admitted = 0
if allowed > 0 then
  local buyers = redis.call('ZPOPMIN', KEYS[2], allowed) -- buyerId, score, buyerId, score, ...
  for i = 1, #buyers, 2 do
    admitted = admitted + 1
    local key = KEYS[5] .. buyers[i]
    redis.call('HSET', key, 'jti', ARGV[8 + admitted], 'expiresAt', ARGV[7])
    -- Longer than the admission is valid, so the buyer can still be told that it has expired.
    redis.call('EXPIRE', key, 600)
    redis.call('ZADD', KEYS[3], ARGV[7], buyers[i])
  end
end

-- The measured pace, for the estimated wait: the average of the last five full seconds. It counts how many
-- buyers could have come in, so a short line does not look like a slow one.
local second = math.floor(now / 1000)
redis.call('INCRBY', KEYS[6] .. second, allowed)
redis.call('EXPIRE', KEYS[6] .. second, 10)
local sum, seconds = 0, 0
for i = 1, 5 do
  local count = redis.call('GET', KEYS[6] .. (second - i))
  if count then
    sum, seconds = sum + tonumber(count), seconds + 1
  end
end
if seconds > 0 then
  redis.call('HSET', KEYS[4], 'buyersPerSecond', math.min(rate, math.floor(sum / seconds)))
end

redis.call('HSET', KEYS[4], 'credit', credit - admitted * 1000, 'creditAt', creditAt, 'allUnitsHeld', ARGV[3])
return {'ADMITTED', tostring(admitted)}
