package io.github.akbyk.flashsale.waitingroom.application;

public class QueueUnavailableException extends RuntimeException {

    public QueueUnavailableException(Throwable cause) {
        super(cause);
    }
}
