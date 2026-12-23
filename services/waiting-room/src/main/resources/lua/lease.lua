-- Takes or renews a lease. If its owner dies, the lease runs out and another instance can take it.
-- GET and SET as separate calls from Java could renew a lease that someone else has taken in between.
--
-- KEYS[1] lease
-- ARGV: ownerId, durationMs
--
-- Returns 1 if the caller has the lease now, otherwise 0.

local owner = redis.call('GET', KEYS[1])
if owner and owner ~= ARGV[1] then return 0 end
redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
return 1
