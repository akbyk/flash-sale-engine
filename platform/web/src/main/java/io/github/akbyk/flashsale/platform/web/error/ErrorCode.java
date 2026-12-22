package io.github.akbyk.flashsale.platform.web.error;

import org.springframework.http.HttpStatus;

/**
 * A stable, machine-readable error code. Each service implements this with an enum, so the constant's
 * name is the code clients see.
 */
public interface ErrorCode {

    String name();

    HttpStatus status();

    String title();
}
