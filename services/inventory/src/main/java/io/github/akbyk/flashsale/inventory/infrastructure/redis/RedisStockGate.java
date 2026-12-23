package io.github.akbyk.flashsale.inventory.infrastructure.redis;

import io.github.akbyk.flashsale.inventory.application.ArmResult;
import io.github.akbyk.flashsale.inventory.application.CommitResult;
import io.github.akbyk.flashsale.inventory.application.ReleaseResult;
import io.github.akbyk.flashsale.inventory.application.ReservationAttempt;
import io.github.akbyk.flashsale.inventory.application.StockGate;
import io.github.akbyk.flashsale.inventory.domain.CheckoutResult;
import io.github.akbyk.flashsale.inventory.domain.ReservationResult;
import io.github.akbyk.flashsale.inventory.domain.StockCheck;
import io.github.akbyk.flashsale.inventory.domain.StockLevel;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.core.io.ClassPathResource;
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

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> SWEEP = RedisScript.of(new ClassPathResource("lua/sweep.lua"), List.class);

    private final RedisScripts scripts;

    RedisStockGate(RedisScripts scripts) {
        this.scripts = scripts;
    }

    @Override
    public ArmResult arm(UUID saleId, int total) {
        // Listed first: a sale that is listed but not loaded is harmless, but holds of a loaded sale that is not
        // listed would never expire. A separate call, because the list has no {saleId} (see InventoryKeys).
        scripts.call(redis -> redis.opsForSet().add(InventoryKeys.SALES, saleId.toString()));
        String result = scripts.execute(
                ARM,
                List.of(InventoryKeys.of(saleId, "stock"), InventoryKeys.of(saleId, "total")),
                String.valueOf(total));
        return ArmResult.valueOf(result);
    }

    @Override
    @SuppressWarnings("unchecked")
    public ReservationResult reserve(ReservationAttempt attempt) {
        UUID saleId = attempt.token().saleId();
        UUID buyerId = attempt.token().buyerId();
        // Same order as KEYS and ARGV at the top of reserve.lua.
        List<String> keys = List.of(
                InventoryKeys.of(saleId, "stock"),
                InventoryKeys.of(saleId, "buyer:" + buyerId),
                InventoryKeys.of(saleId, "hold:" + attempt.reservationId()),
                InventoryKeys.of(saleId, "expiry"),
                InventoryKeys.of(saleId, "idem:" + buyerId + ":" + attempt.idempotencyKey()),
                InventoryKeys.of(saleId, "jti:" + attempt.token().jti()),
                InventoryKeys.of(saleId, "committed"),
                InventoryKeys.of(saleId, "total"));
        List<String> answer = scripts.execute(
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
        List<String> answer = scripts.execute(
                CHECKOUT,
                List.of(InventoryKeys.of(saleId, "hold:" + reservationId), InventoryKeys.of(saleId, "expiry")),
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
                InventoryKeys.of(saleId, "hold:" + reservationId),
                InventoryKeys.of(saleId, "expiry"),
                InventoryKeys.of(saleId, "committed"),
                InventoryKeys.of(saleId, "stock"),
                InventoryKeys.of(saleId, "drift"),
                InventoryKeys.of(saleId, "buyer:"));
        return CommitResult.valueOf(scripts.execute(COMMIT, keys, reservationId.toString()));
    }

    @Override
    public ReleaseResult giveBack(UUID saleId, UUID reservationId, UUID buyerId) {
        List<String> keys = List.of(
                InventoryKeys.of(saleId, "hold:" + reservationId),
                InventoryKeys.of(saleId, "expiry"),
                InventoryKeys.of(saleId, "stock"),
                InventoryKeys.of(saleId, "drift"),
                InventoryKeys.of(saleId, "buyer:"));
        return ReleaseResult.valueOf(scripts.execute(RELEASE, keys, reservationId.toString(), buyerId.toString()));
    }

    @Override
    public Optional<StockLevel> stockLevel(UUID saleId) {
        return check(saleId, List.of()).map(StockCheck::level);
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<StockCheck> check(UUID saleId, List<UUID> buyerIds) {
        Stream<String> counters = Stream.of("total", "stock", "committed", "expiry");
        Stream<String> buyers = buyerIds.stream().map(buyerId -> "buyer:" + buyerId);
        List<String> keys = Stream.concat(counters, buyers)
                .map(name -> InventoryKeys.of(saleId, name))
                .toList();
        List<String> answer = scripts.execute(STOCK, keys);
        if (answer.isEmpty()) {
            return Optional.empty();
        }
        StockLevel level = new StockLevel(
                Integer.parseInt(answer.get(0)),
                Integer.parseInt(answer.get(1)),
                Integer.parseInt(answer.get(2)),
                Integer.parseInt(answer.get(3)));
        Set<UUID> holders = new HashSet<>();
        for (int i = 0; i < buyerIds.size(); i++) {
            if (answer.get(4 + i).equals("1")) {
                holders.add(buyerIds.get(i));
            }
        }
        return Optional.of(new StockCheck(level, holders));
    }

    @Override
    public Set<UUID> loadedSales() {
        return scripts.call(redis -> redis.opsForSet().members(InventoryKeys.SALES)).stream()
                .map(UUID::fromString)
                .collect(Collectors.toSet());
    }

    @Override
    public int releaseExpired(UUID saleId, Instant now, int limit) {
        List<String> keys = List.of(
                InventoryKeys.of(saleId, "expiry"),
                InventoryKeys.of(saleId, "stock"),
                InventoryKeys.of(saleId, "drift"),
                InventoryKeys.of(saleId, "hold:"),
                InventoryKeys.of(saleId, "buyer:"));
        return scripts.execute(SWEEP, keys, millis(now), String.valueOf(limit)).size();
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
}
