-- Starts the checkout of a hold and gives the payment more time.
--
-- KEYS[1] hold hash     fs:inv:{saleId}:hold:{reservationId}
-- KEYS[2] expiry zset   fs:inv:{saleId}:expiry
-- ARGV: reservationId, buyerId, nowMs, newExpiresAtMs

local hold = redis.call('HMGET', KEYS[1], 'state', 'buyerId', 'expiresAt')
local state, buyerId, expiresAt = hold[1], hold[2], hold[3]

if not state then return {'NOT_FOUND'} end
if buyerId ~= ARGV[2] then return {'NOT_OWNED'} end

-- The sweeper runs every 500 ms, so an expired hold can still say HELD. The time decides, not the state.
if tonumber(expiresAt) <= tonumber(ARGV[3]) then return {'EXPIRED'} end

-- A retry gets the first answer. Extending again would let a buyer keep a unit forever without paying.
if state == 'CHECKING_OUT' then return {'CHECKING_OUT', expiresAt} end
if state ~= 'HELD' then return {'EXPIRED'} end

redis.call('HSET', KEYS[1], 'state', 'CHECKING_OUT', 'expiresAt', ARGV[4])
redis.call('ZADD', KEYS[2], ARGV[4], ARGV[1])
return {'CHECKING_OUT', ARGV[4]}
