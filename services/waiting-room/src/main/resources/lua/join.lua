-- Puts a buyer at the end of the line, or returns the place or the admission they already have.
-- The check of the sale and the joining are one step, so nobody can join after the sale has closed.
--
-- KEYS[1] state                 fs:wr:{saleId}:state
-- KEYS[2] number of last buyer  fs:wr:{saleId}:seq
-- KEYS[3] line                  fs:wr:{saleId}:queue
-- KEYS[4] admission             fs:wr:{saleId}:admitted:{buyerId}
-- KEYS[5] admission loop        fs:wr:{saleId}:loop
-- ARGV: buyerId, nowMs
--
-- Returns {'SALE_NOT_FOUND'}, {'SALE_NOT_LIVE'}, {'SOLD_OUT'}, {'ADMITTED', jti, expiresAtMs} or
-- {'JOINED', position, queueLength, allUnitsHeld, buyersPerSecond}; see status.lua for the last two.

local state = redis.call('GET', KEYS[1])
if not state then return {'SALE_NOT_FOUND'} end
if state == 'SOLD_OUT' then return {'SOLD_OUT'} end
if state ~= 'OPEN' then return {'SALE_NOT_LIVE'} end

local admission = redis.call('HMGET', KEYS[4], 'jti', 'expiresAt')
if admission[1] and tonumber(admission[2]) > tonumber(ARGV[2]) then
  return {'ADMITTED', admission[1], admission[2]}
end

-- A counter and not the clock: two buyers in the same millisecond must not share a place.
if not redis.call('ZSCORE', KEYS[3], ARGV[1]) then
  redis.call('ZADD', KEYS[3], redis.call('INCR', KEYS[2]), ARGV[1])
  -- An expired admission is history once the buyer is in line again.
  redis.call('DEL', KEYS[4])
end

local loop = redis.call('HMGET', KEYS[5], 'allUnitsHeld', 'buyersPerSecond')
return {
  'JOINED',
  tostring(redis.call('ZRANK', KEYS[3], ARGV[1]) + 1),
  tostring(redis.call('ZCARD', KEYS[3])),
  loop[1] or '0',
  loop[2] or ''
}
