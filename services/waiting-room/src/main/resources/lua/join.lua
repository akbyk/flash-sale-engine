-- Puts a buyer at the end of the line, or returns the place they already have.
-- The check of the sale and the joining are one step, so nobody can join after the sale has closed.
--
-- KEYS[1] state                 fs:wr:{saleId}:state
-- KEYS[2] number of last buyer  fs:wr:{saleId}:seq
-- KEYS[3] line                  fs:wr:{saleId}:queue
-- ARGV: buyerId
--
-- Returns {'SALE_NOT_FOUND'}, {'SALE_NOT_LIVE'} or {'JOINED', position, queueLength}.

local state = redis.call('GET', KEYS[1])
if not state then return {'SALE_NOT_FOUND'} end
if state ~= 'OPEN' then return {'SALE_NOT_LIVE'} end

-- A counter and not the clock: two buyers in the same millisecond must not share a place.
if not redis.call('ZSCORE', KEYS[3], ARGV[1]) then
  redis.call('ZADD', KEYS[3], redis.call('INCR', KEYS[2]), ARGV[1])
end

return {'JOINED', tostring(redis.call('ZRANK', KEYS[3], ARGV[1]) + 1), tostring(redis.call('ZCARD', KEYS[3]))}
