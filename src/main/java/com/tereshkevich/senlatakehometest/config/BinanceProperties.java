package com.tereshkevich.senlatakehometest.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "binance")
public record BinanceProperties(
        @DefaultValue("PT30S") Duration pollInterval,
        @DefaultValue("BNBUSDT") String symbol,
        @DefaultValue("https://api.binance.com") String baseUrl,
        @DefaultValue Scheduler scheduler,
        @DefaultValue Client client
) {

    private static final Duration MIN_POLL_INTERVAL = Duration.ofMillis(1);

    public BinanceProperties {
        if (pollInterval == null || pollInterval.compareTo(MIN_POLL_INTERVAL) < 0) {
            throw new IllegalArgumentException(
                    "binance.poll-interval must be a positive duration of at least 1ms");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("binance.base-url must not be blank");
        }
        String trimmedBaseUrl = baseUrl.trim();
        URI uri;
        try {
            uri = URI.create(trimmedBaseUrl);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "binance.base-url must be an absolute http/https URL", ex);
        }
        String scheme = uri.getScheme();
        boolean httpScheme = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        if (!uri.isAbsolute() || !httpScheme || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException(
                    "binance.base-url must be an absolute http/https URL");
        }
    }

    public record Scheduler(
            @DefaultValue("true") boolean enabled
    ) {
    }

    public record Client(
            @DefaultValue("PT3S") Duration connectTimeout,
            @DefaultValue("PT5S") Duration readTimeout,
            @DefaultValue("3") int maxAttempts,
            @DefaultValue("PT0.5S") Duration retryBackoff,
            @DefaultValue("PT10S") Duration maxRetryBackoff,
            @DefaultValue("PT10S") Duration maxRetryAfter
    ) {
    }
}
