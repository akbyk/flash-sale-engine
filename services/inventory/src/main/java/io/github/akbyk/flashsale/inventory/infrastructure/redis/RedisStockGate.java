package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import io.github.akbyk.flashsale.inventory.application.ArmResult;
import io.github.akbyk.flashsale.inventory.application.ReservationAttempt;
import io.github.akbyk.flashsale.inventory.application.StockGate;
import io.github.akbyk.flashsale.inventory.application.StockUnavailableException;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
class RedisStockGate implements StockGate {

    private static final RedisScript<String> ARM = RedisScript.of(new ClassPathResource("lua/arm.lua"), String.class);

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> RESERVE =
            RedisScript.of(new ClassPathResource("lua/reserve.lua"), List.class);

    private final StringRedisTemplate redis;

    RedisStockGate(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public ArmResult arm(UUID saleId, int total) {
        String result = execute(ARM, List.of(key(saleId, "stock"), key(saleId, "total")), String.valueOf(total));
        return ArmResult.valueOf(result);
    }

    @Override
    @SuppressWarnings("unchecked")
    public ReservationResult reserve(ReservationAttempt attempt) {
        UUID saleId = attempt.token().saleId();
        UUID buyerId = attempt.token().buyerId();
        // Same order as KEYS and ARGV at the top of reserve.lua.
        List<String> keys = List.of(
                key(saleId, "stock"),
                key(saleId, "buyer:" + buyerId),
                key(saleId, "hold:" + attempt.reservationId()),
                key(saleId, "expiry"),
                key(saleId, "idem:" + buyerId + ":" + attempt.idempotencyKey()),
                key(saleId, "jti:" + attempt.token().jti()),
                key(saleId, "committed"),
                key(saleId, "total"));
        List<String> answer = execute(
                RESERVE,
                keys,
                attempt.reservationId().toString(),
                buyerId.toString(),
                millis(attempt.now()),
                millis(attempt.holdExpiresAt()),
                millis(attempt.token().acceptedUntil()));
        return switch (answer.getFirst()) {
            case "HELD" -> held(answer.get(1), answer.get(2));
            case "IDEMPOTENT" -> {
                String[] first = answer.get(1).split("\\|");
                yield held(first[0], first[1]);
            }
            case "ALREADY_RESERVED" -> new ReservationResult.AlreadyReserved(UUID.fromString(answer.get(1)));
            case "NOT_ADMITTED" -> new ReservationResult.NotAdmitted();
            case "ALL_UNITS_HELD" -> new ReservationResult.AllUnitsHeld();
            case "SOLD_OUT" -> new ReservationResult.SoldOut();
            default -> throw new IllegalStateException("Unknown answer from reserve.lua: " + answer);
        };
    }

    /** Fails closed: without a clear answer from Redis, nothing counts as reserved. */
    private <T> T execute(RedisScript<T> script, List<String> keys, String... args) {
        try {
            return redis.execute(script, keys, (Object[]) args);
        } catch (DataAccessException e) {
            throw new StockUnavailableException(e);
        }
    }

    private static ReservationResult held(String reservationId, String expiresAtMillis) {
        return new ReservationResult.Held(
                UUID.fromString(reservationId), Instant.ofEpochMilli(Long.parseLong(expiresAtMillis)));
    }

    private static String millis(Instant instant) {
        return String.valueOf(instant.toEpochMilli());
    }

    /** The braces are part of the key: Redis Cluster keeps keys with the same text in braces together. */
    private static String key(UUID saleId, String name) {
        return "fs:inv:{" + saleId + "}:" + name;
    }
}
