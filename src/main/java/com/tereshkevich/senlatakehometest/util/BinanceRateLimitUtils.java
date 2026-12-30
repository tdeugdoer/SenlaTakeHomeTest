package com.tereshkevich.senlatakehometest.util;

import lombok.experimental.UtilityClass;
import org.springframework.http.HttpHeaders;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/**
 * Stateless parsing and time/header helper methods used by the Binance rate limiter.
 */
@UtilityClass
public class BinanceRateLimitUtils {

    /**
     * Parses the {@code Date} response header as an RFC 1123 instant, returning {@code null} when absent or invalid.
     */
    public Instant parseServerDate(HttpHeaders headers) {
        String value = headers == null ? null : headers.getFirst(HttpHeaders.DATE);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return ZonedDateTime.parse(value.strip(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeException | ArithmeticException ex) {
            return null;
        }
    }

    /**
     * Parses a non-negative {@code Retry-After} value expressed in seconds, returning {@code null} when invalid.
     */
    public Duration parseRetryAfter(String rawValue) {
        Long seconds = parseNonNegativeLong(rawValue);
        if (seconds == null) {
            return null;
        }
        try {
            return Duration.ofSeconds(seconds);
        } catch (ArithmeticException ex) {
            return null;
        }
    }

    /**
     * Parses a decimal string containing only digits, returning {@code null} for null, blank or invalid input.
     */
    public Long parseNonNegativeLong(String rawValue) {
        if (rawValue == null) {
            return null;
        }
        String value = rawValue.strip();
        if (value.isEmpty()) {
            return null;
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < '0' || ch > '9') {
                return null;
            }
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * Returns the non-negative millisecond distance from {@code from} to {@code to}, clamped to {@code Long.MAX_VALUE}.
     */
    public long millisBetween(Instant from, Instant to) {
        try {
            return Math.max(0L, Duration.between(from, to).toMillis());
        } catch (ArithmeticException ex) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Converts a duration to milliseconds, returning at least {@code 1} and clamping overflow to {@code Long.MAX_VALUE}.
     */
    public long toMillisAtLeastOne(Duration duration) {
        try {
            return Math.max(1L, duration.toMillis());
        } catch (ArithmeticException ex) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Returns the start of the next UTC minute after the given instant.
     */
    public Instant nextMinuteStart(Instant serverNow) {
        return serverNow.truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.MINUTES);
    }

}
