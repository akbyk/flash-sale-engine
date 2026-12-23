-- Marks a unit as sold, after its order was confirmed. Repeating it changes nothing.
--
-- KEYS[1] hold hash            fs:inv:{saleId}:hold:{reservationId}
-- KEYS[2] expiry zset          fs:inv:{saleId}:expiry
-- KEYS[3] committed            fs:inv:{saleId}:committed
-- KEYS[4] stock                fs:inv:{saleId}:stock
-- KEYS[5] drift                fs:inv:{saleId}:drift
-- KEYS[6] buyer index prefix   fs:inv:{saleId}:buyer:   (the buyer id is only known from the hold)
-- ARGV: reservationId

local hold = redis.call('HMGET', KEYS[1], 'state', 'buyerId')
local state, buyerId = hold[1], hold[2]

if not state then return 'NOT_FOUND' end
if state == 'COMMITTED' then return 'COMMITTED' end

if state == 'RELEASED' then
  -- Late confirmation: the hold expired while the payment was running, and its unit went back to stock.
  -- Take one unit out again. If none is left, count it as drift; the next release pays it back.
  if tonumber(redis.call('GET', KEYS[4]) or '0') > 0 then
    redis.call('DECR', KEYS[4])
  else
    redis.call('INCR', KEYS[5])
  end
  -- The release removed the buyer from the index. NX keeps a newer hold of the same buyer.
  redis.call('SET', KEYS[6] .. buyerId, ARGV[1], 'NX')
end

redis.call('HSET', KEYS[1], 'state', 'COMMITTED')
redis.call('ZREM', KEYS[2], ARGV[1])
redis.call('INCR', KEYS[3])
-- The hold has reached its end, so Redis may forget it.
redis.call('EXPIRE', KEYS[1], 3600)
return 'COMMITTED'
