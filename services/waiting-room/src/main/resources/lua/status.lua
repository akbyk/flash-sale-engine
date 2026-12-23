-- Reads everything a waiting buyer wants to know in one step, so the position and the length fit together.
--
-- KEYS[1] state   fs:wr:{saleId}:state
-- KEYS[2] line    fs:wr:{saleId}:queue
-- ARGV: buyerId
--
-- Returns {'SALE_NOT_FOUND'}, {'SALE_ENDED'}, {'NOT_IN_QUEUE'} or {'WAITING', position, queueLength}.

local state = redis.call('GET', KEYS[1])
if not state then return {'SALE_NOT_FOUND'} end
if state ~= 'OPEN' then return {'SALE_ENDED'} end

local rank = redis.call('ZRANK', KEYS[2], ARGV[1])
if not rank then return {'NOT_IN_QUEUE'} end
return {'WAITING', tostring(rank + 1), tostring(redis.call('ZCARD', KEYS[2]))}
