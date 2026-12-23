package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import io.github.akbyk.flashsale.inventory.application.ArmResult;
import io.github.akbyk.flashsale.inventory.application.CommitResult;
import io.github.akbyk.flashsale.inventory.application.ReleaseResult;
import io.github.akbyk.flashsale.inventory.application.ReservationAttempt;
import io.github.akbyk.flashsale.inventory.application.StockGate;
import io.github.akbyk.flashsale.inventory.application.StockUnavailableException;
import io.github.akbyk.flashsale.inventory.domain.CheckoutResult;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult;
import io.github.akbyk.flashsale.inventory.domain.StockLevel;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> CHECKOUT =
            RedisScript.of(new ClassPathResource("lua/checkout.lua"), List.class);

    private static final RedisScript<String> COMMIT =
            RedisScript.of(new ClassPathResource("lua/commit.lua"), String.class);

    private static final RedisScript<String> RELEASE =
            RedisScript.of(new ClassPathResource("lua/release.lua"), String.class);

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> STOCK = RedisScript.of(new ClassPathResource("lua/stock.lua"), List.class);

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

    @Override
    @SuppressWarnings("unchecked")
    public CheckoutResult checkOut(UUID saleId, UUID reservationId, UUID buyerId, Instant now, Instant newExpiresAt) {
        List<String> answer = execute(
                CHECKOUT,
                List.of(key(saleId, "hold:" + reservationId), key(saleId, "expiry")),
                reservationId.toString(),
                buyerId.toString(),
                millis(now),
                millis(newExpiresAt));
        return switch (answer.getFirst()) {
            case "CHECKING_OUT" -> new CheckoutResult.CheckingOut(instant(answer.get(1)));
            case "EXPIRED" -> new CheckoutResult.HoldExpired();
            case "NOT_OWNED" -> new CheckoutResult.NotOwned();
            case "NOT_FOUND" -> new CheckoutResult.NotFound();
            default -> throw new IllegalStateException("Unknown answer from checkout.lua: " + answer);
        };
    }

    @Override
    public CommitResult commit(UUID saleId, UUID reservationId) {
        List<String> keys = List.of(
                key(saleId, "hold:" + reservationId),
                key(saleId, "expiry"),
                key(saleId, "committed"),
                key(saleId, "stock"),
                key(saleId, "drift"),
                key(saleId, "buyer:"));
        return CommitResult.valueOf(execute(COMMIT, keys, reservationId.toString()));
    }

    @Override
    public ReleaseResult giveBack(UUID saleId, UUID reservationId, UUID buyerId) {
        List<String> keys = List.of(
                key(saleId, "hold:" + reservationId),
                key(saleId, "expiry"),
                key(saleId, "stock"),
                key(saleId, "drift"),
                key(saleId, "buyer:"));
        return ReleaseResult.valueOf(execute(RELEASE, keys, reservationId.toString(), buyerId.toString()));
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<StockLevel> stockLevel(UUID saleId) {
        List<String> counters = execute(
                STOCK,
                List.of(key(saleId, "total"), key(saleId, "stock"), key(saleId, "committed"), key(saleId, "expiry")));
        if (counters.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new StockLevel(
                Integer.parseInt(counters.get(0)),
                Integer.parseInt(counters.get(1)),
                Integer.parseInt(counters.get(2)),
                Integer.parseInt(counters.get(3))));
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
        return new ReservationResult.Held(UUID.fromString(reservationId), instant(expiresAtMillis));
    }

    private static Instant instant(String millis) {
        return Instant.ofEpochMilli(Long.parseLong(millis));
    }

    private static String millis(Instant instant) {
        return String.valueOf(instant.toEpochMilli());
    }

    /** The braces are part of the key: Redis Cluster keeps keys with the same text in braces together. */
    private static String key(UUID saleId, String name) {
        return "fs:inv:{" + saleId + "}:" + name;
    }
}
