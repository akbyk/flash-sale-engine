package io.github.akbyk.flashsale.sample.application;

import org.springframework.jdbc.core.simple.JdbcClient;

record BadUsesSql(JdbcClient jdbc) {}
