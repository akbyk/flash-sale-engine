-- Loads the stock of a sale. Repeating the call must never refill a sale that is already selling.
--
-- KEYS[1] stock   fs:inv:{saleId}:stock
-- KEYS[2] total   fs:inv:{saleId}:total
-- ARGV: total

local total = redis.call('GET', KEYS[2])
if not total then
  redis.call('MSET', KEYS[1], ARGV[1], KEYS[2], ARGV[1])
  return 'ARMED'
end

if total == ARGV[1] then return 'ARMED' end
return 'DIFFERENT_TOTAL'
