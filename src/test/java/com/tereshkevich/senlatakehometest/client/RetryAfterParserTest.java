package com.tereshkevich.senlatakehometest.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

import org.junit.jupiter.api.Test;

class RetryAfterParserTest {

    private static final Instant NOW = Instant.parse("2026-09-30T12:00:00Z");
    private static final Duration MAX = Duration.ofSeconds(10);

    @Test
    void returnsEmptyForNullBlankOrUnparseableValues() {
        assertThat(RetryAfterParser.parse(null, NOW, MAX)).isEmpty();
        assertThat(RetryAfterParser.parse("", NOW, MAX)).isEmpty();
        assertThat(RetryAfterParser.parse("   ", NOW, MAX)).isEmpty();
        assertThat(RetryAfterParser.parse("soon", NOW, MAX)).isEmpty();
        assertThat(RetryAfterParser.parse("-5", NOW, MAX)).isEmpty();
    }

    @Test
    void parsesDeltaSeconds() {
        assertThat(RetryAfterParser.parse("0", NOW, MAX)).contains(Duration.ZERO);
        assertThat(RetryAfterParser.parse(" 5 ", NOW, MAX)).contains(Duration.ofSeconds(5));
    }

    @Test
    void capsByMaxRetryAfter() {
        assertThat(RetryAfterParser.parse("60", NOW, MAX)).contains(MAX);
    }

    @Test
    void returnsUncappedValueWhenMaxIsNull() {
        assertThat(RetryAfterParser.parse("60", NOW, null)).contains(Duration.ofSeconds(60));
    }

    @Test
    void ignoresNegativeMaxRetryAfterAndNeverReturnsNegativeDelay() {
        assertThat(RetryAfterParser.parse("60", NOW, Duration.ofSeconds(-5)))
                .contains(Duration.ofSeconds(60));
        String pastDate = DateTimeFormatter.RFC_1123_DATE_TIME
                .format(NOW.minusSeconds(30).atZone(ZoneOffset.UTC));
        assertThat(RetryAfterParser.parse(pastDate, NOW, Duration.ofSeconds(-5)))
                .contains(Duration.ZERO);
    }

    @Test
    void zeroMaxRetryAfterCapsDelayToZero() {
        assertThat(RetryAfterParser.parse("60", NOW, Duration.ZERO)).contains(Duration.ZERO);
    }

    @Test
    void returnsEmptyForOverflowingSecondsValue() {
        // Long.MAX_VALUE still fits, and is capped by maxRetryAfter (or kept uncapped)
        assertThat(RetryAfterParser.parse(String.valueOf(Long.MAX_VALUE), NOW, MAX)).contains(MAX);
        assertThat(RetryAfterParser.parse(String.valueOf(Long.MAX_VALUE), NOW, null))
                .contains(Duration.ofSeconds(Long.MAX_VALUE));
        // Long.MAX_VALUE + 1 and larger values overflow and are treated as unparseable
        assertThat(RetryAfterParser.parse("9223372036854775808", NOW, MAX)).isEmpty();
        assertThat(RetryAfterParser.parse("99999999999999999999999999", NOW, MAX)).isEmpty();
        assertThat(RetryAfterParser.parse("99999999999999999999999999", NOW, null)).isEmpty();
    }

    @Test
    void rejectsUnicodeDigits() {
        // Character::isDigit принял бы Unicode-цифры, мы принимаем только ASCII '0'..'9'.
        assertThat(RetryAfterParser.parse("\u0661\u0662", NOW, MAX)).isEmpty(); // арабско-индицкие 1, 2
        assertThat(RetryAfterParser.parse("\uFF10\uFF11", NOW, MAX)).isEmpty(); // full-width 0, 1
    }

    @Test
    void parsesHttpDateInFuture() {
        String header = DateTimeFormatter.RFC_1123_DATE_TIME
                .format(NOW.plusSeconds(7).atZone(ZoneOffset.UTC));

        assertThat(RetryAfterParser.parse(header, NOW, MAX)).contains(Duration.ofSeconds(7));
    }

    @Test
    void returnsZeroForHttpDateInThePast() {
        String header = DateTimeFormatter.RFC_1123_DATE_TIME
                .format(ZonedDateTime.ofInstant(NOW.minusSeconds(30), ZoneOffset.UTC));

        assertThat(RetryAfterParser.parse(header, NOW, MAX)).contains(Duration.ZERO);
    }
}
