package io.github.akbyk.flashsale.waitingroom.infrastructure.redis;

import io.github.akbyk.flashsale.waitingroom.application.QueueUnavailableException;
import io.github.akbyk.flashsale.waitingroom.application.WaitingLine;
import io.github.akbyk.flashsale.waitingroom.domain.JoinResult;
import io.github.akbyk.flashsale.waitingroom.domain.QueuePlace;
import io.github.akbyk.flashsale.waitingroom.domain.QueueStatus;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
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

    private final StringRedisTemplate redis;

    RedisWaitingLine(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Two commands are safe here: a closed sale never opens again, so the second one cannot see an old "open". */
    @Override
    public boolean open(UUID saleId) {
        String key = key(saleId, "state");
        return call(r -> Boolean.TRUE.equals(r.opsForValue().setIfAbsent(key, OPEN))
                || OPEN.equals(r.opsForValue().get(key)));
    }

    @Override
    public boolean close(UUID saleId) {
        return call(r -> Boolean.TRUE.equals(r.opsForValue().setIfPresent(key(saleId, "state"), CLOSED)));
    }

    @Override
    @SuppressWarnings("unchecked")
    public JoinResult join(UUID saleId, UUID buyerId) {
        List<String> keys = List.of(key(saleId, "state"), key(saleId, "seq"), key(saleId, "queue"));
        List<String> result = call(r -> r.execute(JOIN, keys, buyerId.toString()));
        return switch (result.getFirst()) {
            case "JOINED" -> new JoinResult.Joined(place(result));
            case "SALE_NOT_LIVE" -> new JoinResult.SaleNotLive();
            case "SALE_NOT_FOUND" -> new JoinResult.SaleNotFound();
            default -> throw new IllegalStateException("Unknown answer from join.lua: " + result);
        };
    }

    @Override
    @SuppressWarnings("unchecked")
    public QueueStatus status(UUID saleId, UUID buyerId) {
        List<String> keys = List.of(key(saleId, "state"), key(saleId, "queue"));
        List<String> result = call(r -> r.execute(STATUS, keys, buyerId.toString()));
        return switch (result.getFirst()) {
            case "WAITING" -> new QueueStatus.Waiting(place(result));
            case "NOT_IN_QUEUE" -> new QueueStatus.NotInQueue();
            case "SALE_ENDED" -> new QueueStatus.SaleEnded();
            case "SALE_NOT_FOUND" -> new QueueStatus.SaleNotFound();
            default -> throw new IllegalStateException("Unknown answer from status.lua: " + result);
        };
    }

    @Override
    public void leave(UUID saleId, UUID buyerId) {
        call(r -> r.opsForZSet().remove(key(saleId, "queue"), buyerId.toString()));
    }

    private <T> T call(Function<StringRedisTemplate, T> command) {
        try {
            return command.apply(redis);
        } catch (DataAccessException e) {
            throw new QueueUnavailableException(e);
        }
    }

    private static QueuePlace place(List<String> result) {
        return new QueuePlace(Long.parseLong(result.get(1)), Long.parseLong(result.get(2)));
    }

    /** The braces are part of the key: Redis Cluster keeps keys with the same text in braces together. */
    private static String key(UUID saleId, String name) {
        return "fs:wr:{" + saleId + "}:" + name;
    }
}
