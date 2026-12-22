package com.tereshkevich.senlatakehometest.client;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * Parses the HTTP {@code Retry-After} header (delta-seconds or RFC 1123 HTTP-date)
 * and caps the resulting delay by {@code maxRetryAfter}.
 */
public final class RetryAfterParser {

    private RetryAfterParser() {
    }

    /**
     * @param headerValue   raw header value, may be {@code null} or blank
     * @param now           current instant used to interpret HTTP-date values
     * @param maxRetryAfter upper bound for the returned duration, may be {@code null} or negative (no cap)
     * @return non-negative delay to wait before retrying, or empty if the header is missing/unparseable
     */
    public static Optional<Duration> parse(String headerValue, Instant now, Duration maxRetryAfter) {
        if (headerValue == null || headerValue.isBlank()) {
            return Optional.empty();
        }
        String value = headerValue.trim();

        Duration delay = parseSeconds(value)
                .or(() -> parseHttpDate(value, now))
                .orElse(null);
        if (delay == null) {
            return Optional.empty();
        }
        if (delay.isNegative()) {
            delay = Duration.ZERO;
        }
        if (maxRetryAfter != null && !maxRetryAfter.isNegative() && delay.compareTo(maxRetryAfter) > 0) {
            delay = maxRetryAfter;
        }
        if (delay.isNegative()) {
            // Defensive: the returned delay must never be negative.
            delay = Duration.ZERO;
        }
        return Optional.of(delay);
    }

    private static Optional<Duration> parseSeconds(String value) {
        // Только ASCII-цифры: Unicode-цифры (например, арабско-индицкие) не принимаются.
        if (value.isEmpty() || !value.chars().allMatch(ch -> ch >= '0' && ch <= '9')) {
            return Optional.empty();
        }
        try {
            return Optional.of(Duration.ofSeconds(Long.parseLong(value)));
        } catch (NumberFormatException ex) {
            // Переполнение: сервер просит подождать дольше, чем можно представить — считаем нераспознанным.
            return Optional.empty();
        }
    }

    private static Optional<Duration> parseHttpDate(String value, Instant now) {
        try {
            Instant retryAt = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return Optional.of(Duration.between(now, retryAt));
        } catch (DateTimeParseException ex) {
            return Optional.empty();
        }
    }
}
