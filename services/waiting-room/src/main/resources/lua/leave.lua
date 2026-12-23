-- Takes a buyer out of the line. A buyer who was already let in frees their turn for someone else.
--
-- KEYS[1] line                fs:wr:{saleId}:queue
-- KEYS[2] unused admissions   fs:wr:{saleId}:unused
-- KEYS[3] admission           fs:wr:{saleId}:admitted:{buyerId}
-- ARGV: buyerId

redis.call('ZREM', KEYS[1], ARGV[1])
redis.call('ZREM', KEYS[2], ARGV[1])
redis.call('DEL', KEYS[3])
return 1
