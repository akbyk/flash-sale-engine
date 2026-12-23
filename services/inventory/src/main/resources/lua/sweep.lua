-- Returns the units of expired holds to stock, a limited number per call, so that other commands never
-- wait long. The steps for one hold are the same as in release.lua; change both together.
--
-- KEYS[1] expiry zset          fs:inv:{saleId}:expiry
-- KEYS[2] stock                fs:inv:{saleId}:stock
-- KEYS[3] drift                fs:inv:{saleId}:drift
-- KEYS[4] hold prefix          fs:inv:{saleId}:hold:
-- KEYS[5] buyer index prefix   fs:inv:{saleId}:buyer:
-- ARGV: nowMs, limit
--
-- Returns the ids of the released reservations.

local expired = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, ARGV[2])
local released = {}

for _, id in ipairs(expired) do
  local holdKey = KEYS[4] .. id
  local hold = redis.call('HMGET', holdKey, 'state', 'buyerId')
  local state, buyerId = hold[1], hold[2]
  redis.call('ZREM', KEYS[1], id)
  if state == 'HELD' or state == 'CHECKING_OUT' then
    redis.call('HSET', holdKey, 'state', 'RELEASED')
    redis.call('DEL', KEYS[5] .. buyerId)
    if tonumber(redis.call('GET', KEYS[3]) or '0') > 0 then
      redis.call('DECR', KEYS[3])
    else
      redis.call('INCR', KEYS[2])
    end
    redis.call('EXPIRE', holdKey, 3600)
    released[#released + 1] = id
  end
end

return released
