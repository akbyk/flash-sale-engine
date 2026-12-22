package io.github.akbyk.flashsale.sample.application;

import org.springframework.beans.factory.annotation.Autowired;

class BadFieldInjection {

    @Autowired
    StockService service;
}
