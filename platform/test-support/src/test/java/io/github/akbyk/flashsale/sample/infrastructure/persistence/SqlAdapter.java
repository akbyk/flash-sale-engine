package io.github.akbyk.flashsale.sample.infrastructure.persistence;

import org.springframework.jdbc.core.simple.JdbcClient;

record SqlAdapter(JdbcClient jdbc) {}
