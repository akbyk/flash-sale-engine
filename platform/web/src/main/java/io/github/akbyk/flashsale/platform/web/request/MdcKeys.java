package io.github.akbyk.flashsale.platform.web.request;

/** Names of the values attached to every log line of a request. */
public final class MdcKeys {

    public static final String REQUEST_ID = "requestId";
    public static final String TRACE_ID = "traceId";
    public static final String BUYER_ID = "buyerId";
    public static final String SALE_ID = "saleId";

    private MdcKeys() {}
}
