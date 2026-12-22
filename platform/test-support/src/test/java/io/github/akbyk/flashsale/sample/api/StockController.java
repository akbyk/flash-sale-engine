package io.github.akbyk.flashsale.sample.api;

import io.github.akbyk.flashsale.sample.application.StockService;

public record StockController(StockService service) {}
