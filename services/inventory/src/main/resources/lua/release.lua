-- Returns the unit of a hold to stock. Repeating it changes nothing.
--
-- KEYS[1] hold hash            fs:inv:{saleId}:hold:{reservationId}
-- KEYS[2] expiry zset          fs:inv:{saleId}:expiry
-- KEYS[3] stock                fs:inv:{saleId}:stock
-- KEYS[4] drift                fs:inv:{saleId}:drift
-- KEYS[5] buyer index prefix   fs:inv:{saleId}:buyer:   (the buyer id is only known from the hold)
-- ARGV: reservationId, buyerId
--
-- With a buyerId, the buyer gives the unit back. That is only allowed before the checkout: during a
-- payment, the unit could otherwise be sold to someone else. With an empty buyerId, the system releases
-- the hold after a cancelled order, and a running checkout is released too.

local hold = redis.call('HMGET', KEYS[1], 'state', 'buyerId')
local state, buyerId = hold[1], hold[2]
local byBuyer = ARGV[2] ~= ''

-- A foreign reservation looks like an unknown one, so nobody can test which ids exist.
if not state or (byBuyer and buyerId ~= ARGV[2]) then return 'NOT_FOUND' end
if state == 'RELEASED' then return 'ALREADY_RELEASED' end
if state == 'COMMITTED' or (byBuyer and state == 'CHECKING_OUT') then return 'CHECKOUT_STARTED' end

redis.call('HSET', KEYS[1], 'state', 'RELEASED')
redis.call('ZREM', KEYS[2], ARGV[1])
redis.call('DEL', KEYS[5] .. buyerId)
-- Drift means a unit was sold while no stock was left. This unit pays it back instead of being sold again.
if tonumber(redis.call('GET', KEYS[4]) or '0') > 0 then
  redis.call('DECR', KEYS[4])
else
  redis.call('INCR', KEYS[3])
end
-- The hold has ended. It is kept for an hour, because a late confirmation still needs it.
redis.call('EXPIRE', KEYS[1], 3600)
return 'RELEASED'
