package io.github.akbyk.flashsale.sample.application;

import io.github.akbyk.flashsale.platform.testsupport.RedisTestConfiguration;
import io.github.akbyk.flashsale.sample.domain.Stock;

/** Uses its own domain and a platform class, both allowed. */
public record StockService(Stock stock, RedisTestConfiguration platform) {}
