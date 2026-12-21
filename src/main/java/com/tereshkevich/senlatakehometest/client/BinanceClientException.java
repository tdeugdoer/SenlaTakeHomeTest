package com.tereshkevich.senlatakehometest.client;

import java.time.Duration;

/**
 * Signals a failure while requesting the average price from Binance.
 * Carries optional HTTP status code and retry metadata for the client retry loop.
 */
public class BinanceClientException extends RuntimeException {

    private final Integer statusCode;
    private final boolean retryable;
    private final Duration retryAfter;

    public BinanceClientException(String message) {
        this(message, null, false, null, null);
    }

    public BinanceClientException(String message, Throwable cause) {
        this(message, null, false, null, cause);
    }

    public BinanceClientException(String message, Integer statusCode, boolean retryable,
                                  Duration retryAfter, Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
        this.retryable = retryable;
        this.retryAfter = retryAfter;
    }

    public static BinanceClientException retryable(String message, Integer statusCode,
                                                   Duration retryAfter, Throwable cause) {
        return new BinanceClientException(message, statusCode, true, retryAfter, cause);
    }

    public static BinanceClientException nonRetryable(String message, Integer statusCode, Throwable cause) {
        return new BinanceClientException(message, statusCode, false, null, cause);
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public boolean isRetryable() {
        return retryable;
    }

    /**
     * Delay requested by the server via the {@code Retry-After} header, already capped.
     * {@code null} when the server did not provide a usable value.
     */
    public Duration getRetryAfter() {
        return retryAfter;
    }
}
