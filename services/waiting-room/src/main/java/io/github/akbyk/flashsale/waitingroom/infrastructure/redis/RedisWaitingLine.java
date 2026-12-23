package io.github.akbyk.flashsale.waitingroom.infrastructure.redis;

import io.github.akbyk.flashsale.platform.security.AdmissionToken;
import io.github.akbyk.flashsale.waitingroom.application.WaitingLine;
import io.github.akbyk.flashsale.waitingroom.domain.JoinResult;
import io.github.akbyk.flashsale.waitingroom.domain.QueuePlace;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
class RedisWaitingLine implements WaitingLine {

    private static final String OPEN = "OPEN";
    private static final String CLOSED = "CLOSED";

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> JOIN = RedisScript.of(new ClassPathResource("lua/join.lua"), List.class);

    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> STATUS = RedisScript.of(new ClassPathResource("lua/status.lua"), List.class);

    private static final RedisScript<Long> LEAVE = RedisScript.of(new ClassPathResource("lua/leave.lua"), Long.class);

    private final RedisScripts scripts;

    RedisWaitingLine(RedisScripts scripts) {
        this.scripts = scripts;
    }

    /**
     * Separate commands are safe here. The sale is listed first: a listed sale that is not open is harmless, but an
     * open one that is not listed would never let anyone in. And an ended sale never opens again, so the last command
     * cannot see an old "open".
     */
    @Override
    public boolean open(UUID saleId) {
        String key = WaitingRoomKeys.of(saleId, "state");
        return scripts.call(redis -> {
            redis.opsForSet().add(WaitingRoomKeys.SALES, saleId.toString());
            return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, OPEN))
                    || OPEN.equals(redis.opsForValue().get(key));
        });
    }

    /** The admission loop takes the sale off the list when it sees that it has closed. */
    @Override
    public boolean close(UUID saleId) {
        String key = WaitingRoomKeys.of(saleId, "state");
        return scripts.call(redis -> Boolean.TRUE.equals(redis.opsForValue().setIfPresent(key, CLOSED)));
    }

    @Override
    @SuppressWarnings("unchecked")
    public JoinResult join(UUID saleId, UUID buyerId, Instant now) {
        List<String> keys = List.of(
                WaitingRoomKeys.of(saleId, "state"),
                WaitingRoomKeys.of(saleId, "seq"),
                WaitingRoomKeys.of(saleId, "queue"),
                WaitingRoomKeys.of(saleId, "admitted:" + buyerId),
                WaitingRoomKeys.of(saleId, "loop"));
        List<String> answer = scripts.execute(JOIN, keys, buyerId.toString(), String.valueOf(now.toEpochMilli()));
        return switch (answer.getFirst()) {
            case "JOINED" -> new JoinResult.Joined(place(answer));
            case "ADMITTED" -> new JoinResult.AlreadyAdmitted(admission(saleId, buyerId, answer));
            case "SOLD_OUT" -> new JoinResult.SoldOut();
            case "SALE_NOT_LIVE" -> new JoinResult.SaleNotLive();
            case "SALE_NOT_FOUND" -> new JoinResult.SaleNotFound();
            default -> throw new IllegalStateException("Unknown answer from join.lua: " + answer);
        };
    }

    @Override
    @SuppressWarnings("unchecked")
    public QueueStatus status(UUID saleId, UUID buyerId, Instant now) {
        List<String> keys = List.of(
                WaitingRoomKeys.of(saleId, "state"),
                WaitingRoomKeys.of(saleId, "queue"),
                WaitingRoomKeys.of(saleId, "admitted:" + buyerId),
                WaitingRoomKeys.of(saleId, "loop"));
        List<String> answer = scripts.execute(STATUS, keys, buyerId.toString(), String.valueOf(now.toEpochMilli()));
        return switch (answer.getFirst()) {
            case "WAITING" -> new QueueStatus.Waiting(place(answer));
            case "ADMITTED" -> new QueueStatus.Admitted(admission(saleId, buyerId, answer));
            case "ADMISSION_EXPIRED" -> new QueueStatus.AdmissionExpired();
            case "NOT_IN_QUEUE" -> new QueueStatus.NotInQueue();
            case "SOLD_OUT" -> new QueueStatus.SoldOut();
            case "SALE_ENDED" -> new QueueStatus.SaleEnded();
            case "SALE_NOT_FOUND" -> new QueueStatus.SaleNotFound();
            default -> throw new IllegalStateException("Unknown answer from status.lua: " + answer);
        };
    }

    @Override
    public void leave(UUID saleId, UUID buyerId) {
        List<String> keys = List.of(
                WaitingRoomKeys.of(saleId, "queue"),
                WaitingRoomKeys.of(saleId, "unused"),
                WaitingRoomKeys.of(saleId, "admitted:" + buyerId));
        scripts.execute(LEAVE, keys, buyerId.toString());
    }

    private static QueuePlace place(List<String> answer) {
        String buyersPerSecond = answer.get(4);
        return new QueuePlace(
                Long.parseLong(answer.get(1)),
                Long.parseLong(answer.get(2)),
                answer.get(3).equals("1"),
                buyersPerSecond.isEmpty() ? Optional.empty() : Optional.of(Integer.valueOf(buyersPerSecond)));
    }

    private static AdmissionToken admission(UUID saleId, UUID buyerId, List<String> answer) {
        return new AdmissionToken(
                saleId, buyerId, UUID.fromString(answer.get(1)), Instant.ofEpochMilli(Long.parseLong(answer.get(2))));
    }
}
