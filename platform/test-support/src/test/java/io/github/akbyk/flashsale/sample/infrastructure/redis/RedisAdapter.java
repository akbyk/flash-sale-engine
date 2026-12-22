package io.github.akbyk.flashsale.sample.infrastructure.redis;

import org.springframework.data.redis.core.StringRedisTemplate;

public record RedisAdapter(StringRedisTemplate redis) {}
