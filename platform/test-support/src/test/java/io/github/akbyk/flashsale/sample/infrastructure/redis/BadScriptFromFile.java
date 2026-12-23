package io.github.akbyk.flashsale.sample.infrastructure.redis;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.RedisScript;

class BadScriptFromFile {

    static final RedisScript<Long> SCRIPT = RedisScript.of(new ClassPathResource("lua/sample.lua"), Long.class);
}
