-- Reads everything a buyer wants to know in one step, so the answer fits together.
--
-- KEYS[1] state            fs:wr:{saleId}:state
-- KEYS[2] line             fs:wr:{saleId}:queue
-- KEYS[3] admission        fs:wr:{saleId}:admitted:{buyerId}
-- KEYS[4] admission loop   fs:wr:{saleId}:loop
-- ARGV: buyerId, nowMs
--
-- Returns {'SALE_NOT_FOUND'}, {'SALE_ENDED'}, {'SOLD_OUT'}, {'NOT_IN_QUEUE'}, {'ADMISSION_EXPIRED'},
-- {'ADMITTED', jti, expiresAtMs} or {'WAITING', position, queueLength, allUnitsHeld, buyersPerSecond}.
-- allUnitsHeld is '1' or '0'. buyersPerSecond is empty until the loop has measured it.

local state = redis.call('GET', KEYS[1])
if not state then return {'SALE_NOT_FOUND'} end
if state == 'SOLD_OUT' then return {'SOLD_OUT'} end
if state ~= 'OPEN' then return {'SALE_ENDED'} end

local rank = redis.call('ZRANK', KEYS[2], ARGV[1])
if rank then
  local loop = redis.call('HMGET', KEYS[4], 'allUnitsHeld', 'buyersPerSecond')
  return {'WAITING', tostring(rank + 1), tostring(redis.call('ZCARD', KEYS[2])), loop[1] or '0', loop[2] or ''}
end

local admission = redis.call('HMGET', KEYS[3], 'jti', 'expiresAt')
if not admission[1] then return {'NOT_IN_QUEUE'} end
if tonumber(admission[2]) <= tonumber(ARGV[2]) then return {'ADMISSION_EXPIRED'} end
return {'ADMITTED', admission[1], admission[2]}
