package io.github.akbyk.flashsale.sample.api;

import io.github.akbyk.flashsale.sample.infrastructure.redis.RedisAdapter;

record BadController(RedisAdapter adapter) {}
