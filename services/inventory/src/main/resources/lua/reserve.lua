-- Gives one unit to a buyer. Redis runs the whole script as one step, so nothing can happen
-- between "is a unit left?" and "take it". That is what prevents overselling.
--
-- KEYS[1] stock          fs:inv:{saleId}:stock
-- KEYS[2] buyer index    fs:inv:{saleId}:buyer:{buyerId}
-- KEYS[3] hold hash      fs:inv:{saleId}:hold:{reservationId}
-- KEYS[4] expiry zset    fs:inv:{saleId}:expiry
-- KEYS[5] idempotency    fs:inv:{saleId}:idem:{buyerId}:{idempotencyKey}
-- KEYS[6] burned token   fs:inv:{saleId}:jti:{jti}
-- KEYS[7] committed      fs:inv:{saleId}:committed
-- KEYS[8] total          fs:inv:{saleId}:total
-- ARGV: reservationId, buyerId, nowMs, expiresAtMs, tokenAcceptedUntilMs

-- First: a retry must get its old answer, even though its token is burned by now.
local prior = redis.call('GET', KEYS[5])
if prior then return {'IDEMPOTENT', prior} end

-- Before the token check: a buyer who lost the idempotency key (page refresh) also has a burned
-- token, and must still find out which unit is theirs. The caller has verified the buyer id.
local existing = redis.call('GET', KEYS[2])
if existing then return {'ALREADY_RESERVED', existing} end

if redis.call('EXISTS', KEYS[6]) == 1 or tonumber(ARGV[5]) <= tonumber(ARGV[3]) then
  return {'NOT_ADMITTED'}
end

-- A sale that was never loaded has no stock and a total of 0, so it answers SOLD_OUT (fail closed).
local stock = tonumber(redis.call('GET', KEYS[1]) or '-1')
if stock <= 0 then
  local committed = tonumber(redis.call('GET', KEYS[7]) or '0')
  local total = tonumber(redis.call('GET', KEYS[8]) or '0')
  if committed >= total then return {'SOLD_OUT'} end
  return {'ALL_UNITS_HELD'}
end

-- Burned only together with a hold, so an empty shelf never costs the buyer their turn.
-- 120 s is longer than a token lives (60 s plus 2 s clock skew).
redis.call('SET', KEYS[6], '1', 'EX', 120)
redis.call('DECR', KEYS[1])
-- No time limit on the hold: if Redis dropped it, its unit could never return to stock.
redis.call('HSET', KEYS[3], 'state', 'HELD', 'buyerId', ARGV[2], 'createdAt', ARGV[3], 'expiresAt', ARGV[4])
redis.call('SET', KEYS[2], ARGV[1])
redis.call('ZADD', KEYS[4], ARGV[4], ARGV[1])
redis.call('SET', KEYS[5], ARGV[1] .. '|' .. ARGV[4], 'EX', 3600)
return {'HELD', ARGV[1], ARGV[4]}
