-- Reads all counters of a sale in one step. Separate reads could show a unit twice or not at all.
--
-- KEYS[1] total         fs:inv:{saleId}:total
-- KEYS[2] stock         fs:inv:{saleId}:stock
-- KEYS[3] committed     fs:inv:{saleId}:committed
-- KEYS[4] expiry zset   fs:inv:{saleId}:expiry   (contains exactly the active holds)
--
-- Returns total, remaining, held, committed; or nothing if the sale was never loaded.

local total = redis.call('GET', KEYS[1])
if not total then return {} end
return {
  total,
  redis.call('GET', KEYS[2]) or '0',
  tostring(redis.call('ZCARD', KEYS[4])),
  redis.call('GET', KEYS[3]) or '0'
}
