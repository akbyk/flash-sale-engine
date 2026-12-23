package io.github.akbyk.flashsale.waitingroom.infrastructure.redis;

import io.github.akbyk.flashsale.waitingroom.application.AdmissionRound;
import io.github.akbyk.flashsale.waitingroom.application.Admissions;
import io.github.akbyk.flashsale.waitingroom.domain.AdmissionResult;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
class RedisAdmissions implements Admissions {

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> ADMIT = RedisScript.of(new ClassPathResource("lua/admit.lua"), List.class);

    private final RedisScripts scripts;

    RedisAdmissions(RedisScripts scripts) {
        this.scripts = scripts;
    }

    @Override
    public Set<UUID> openSales() {
        return scripts.call(redis -> redis.opsForSet().members(WaitingRoomKeys.SALES)).stream()
                .map(UUID::fromString)
                .collect(Collectors.toSet());
    }

    @Override
    public void forget(UUID saleId) {
        scripts.call(redis -> redis.opsForSet().remove(WaitingRoomKeys.SALES, saleId.toString()));
    }

    @Override
    public List<UUID> unused(UUID saleId, Instant now) {
        String key = WaitingRoomKeys.of(saleId, "unused");
        return scripts
                .call(redis -> redis.opsForZSet().rangeByScore(key, now.toEpochMilli() + 1, Double.POSITIVE_INFINITY))
                .stream()
                .map(UUID::fromString)
                .toList();
    }

    @Override
    @SuppressWarnings("unchecked")
    public AdmissionResult admit(AdmissionRound round) {
        UUID saleId = round.saleId();
        // Same order as KEYS and ARGV at the top of admit.lua.
        List<String> keys = List.of(
                WaitingRoomKeys.of(saleId, "state"),
                WaitingRoomKeys.of(saleId, "queue"),
                WaitingRoomKeys.of(saleId, "unused"),
                WaitingRoomKeys.of(saleId, "loop"),
                WaitingRoomKeys.of(saleId, "admitted:"),
                WaitingRoomKeys.of(saleId, "recent:"));
        List<String> args = new ArrayList<>(List.of(
                String.valueOf(round.now().toEpochMilli()),
                round.stock().soldOut() ? "1" : "0",
                round.stock().allUnitsHeld() ? "1" : "0",
                String.valueOf(round.places()),
                String.valueOf(round.buyersPerSecond()),
                String.valueOf(round.tokenIds().size() * 1000L),
                String.valueOf(round.expiresAt().toEpochMilli()),
                String.valueOf(round.tokenIds().size())));
        round.tokenIds().forEach(id -> args.add(id.toString()));
        round.stock().holders().forEach(id -> args.add(id.toString()));
        List<String> answer = scripts.execute(ADMIT, keys, args.toArray(String[]::new));
        return switch (answer.getFirst()) {
            case "ADMITTED" -> new AdmissionResult.Admitted(Integer.parseInt(answer.get(1)));
            case "SOLD_OUT" -> new AdmissionResult.SoldOut();
            case "SALE_ENDED" -> new AdmissionResult.SaleEnded();
            case "SALE_NOT_FOUND" -> new AdmissionResult.SaleNotFound();
            default -> throw new IllegalStateException("Unknown answer from admit.lua: " + answer);
        };
    }
}
