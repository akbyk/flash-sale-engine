package io.github.akbyk.flashsale.orders.domain;

/**
 * What is for sale and for how much. Fixed once the sale is set up.
 *
 * @param priceMinor in the smallest unit of the currency, for example kuruş
 */
public record SaleTerms(int totalStock, long priceMinor, String currency) {}
