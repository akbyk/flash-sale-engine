package io.github.akbyk.flashsale.platform.web.request;

import java.util.Optional;
import java.util.regex.Pattern;

/** Headers the services pass to each other. */
public final class RequestHeaders {

    public static final String REQUEST_ID = "X-Request-Id";
    public static final String BUYER_ID = "X-Buyer-Id";

    // Stricter than UUID.fromString, which also accepts short forms such as "1-1-1-1-1".
    private static final Pattern UUID_FORMAT =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private RequestHeaders() {}

    /**
     * Returns the value only if it is a UUID. Anything else must not reach the logs, because a client
     * could use it to write fake log lines.
     */
    static Optional<String> validUuid(String value) {
        return Optional.ofNullable(value).filter(v -> UUID_FORMAT.matcher(v).matches());
    }
}
