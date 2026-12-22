package io.github.akbyk.flashsale.sample.application;

import org.springframework.data.redis.core.StringRedisTemplate;

record BadUsesRedis(StringRedisTemplate redis) {}
