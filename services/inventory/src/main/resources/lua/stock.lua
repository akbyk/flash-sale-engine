-- Reads all counters of a sale in one step. Separate reads could show a unit twice or not at all.
-- Can also say which buyers have a unit. That belongs to the same step: a buyer who reserves between two
-- reads would still be missing from the counters, but already show up as having a unit.
--
-- KEYS[1] total         fs:inv:{saleId}:total
-- KEYS[2] stock         fs:inv:{saleId}:stock
-- KEYS[3] committed     fs:inv:{saleId}:committed
-- KEYS[4] expiry zset   fs:inv:{saleId}:expiry   (contains exactly the active holds)
-- KEYS[5...] buyer index of each buyer in question   fs:inv:{saleId}:buyer:{buyerId}
--
-- Returns total, remaining, held, committed and then '1' or '0' for each buyer, in the same order;
-- or nothing if the sale was never loaded.

local total = redis.call('GET', KEYS[1])
if not total then return {} end

local answer = {
  total,
  redis.call('GET', KEYS[2]) or '0',
  tostring(redis.call('ZCARD', KEYS[4])),
  redis.call('GET', KEYS[3]) or '0'
}
for i = 5, #KEYS do
  answer[i] = tostring(redis.call('EXISTS', KEYS[i]))
end
return answer
