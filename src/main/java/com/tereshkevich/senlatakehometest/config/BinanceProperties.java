package com.tereshkevich.senlatakehometest.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.URL;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "binance")
public record BinanceProperties(
        @NotNull @DurationMin(millis = 1) @DefaultValue("PT30S") Duration pollInterval,
        @NotBlank @Size(max = 32) @DefaultValue("BNBUSDT") String symbol,
        @NotBlank @URL(regexp = "^https?://.+", message = "binance.base-url must be an http or https URL")
        @DefaultValue("https://api.binance.com") String baseUrl,
        @Valid @NotNull @DefaultValue Scheduler scheduler,
        @Valid @NotNull @DefaultValue Client client
) {

    public record Scheduler(
            @DefaultValue("true") boolean enabled
    ) {
    }

    public record Client(
            @NotNull @DurationMin(millis = 1) @DefaultValue("PT3S") Duration connectTimeout,
            @NotNull @DurationMin(millis = 1) @DefaultValue("PT5S") Duration readTimeout,
            @Min(1) @DefaultValue("3") int maxAttempts,
            @NotNull @DurationMin(millis = 1) @DefaultValue("PT0.5S") Duration retryBackoff,
            @NotNull @DurationMin(millis = 1) @DefaultValue("PT10S") Duration maxRetryBackoff,
            @NotNull @DurationMin(millis = 1) @DefaultValue("PT3H") Duration limitsRefreshInterval,
            @DefaultValue("true") boolean limitsRefreshEnabled,
            @Min(1) @Max(100) @DefaultValue("90") int weightSafetyPercent
    ) {

        @AssertTrue(message = "binance.client.max-retry-backoff must be a positive duration and not less than retry-backoff")
        public boolean isMaxRetryBackoffValid() {
            return maxRetryBackoff == null || retryBackoff == null || maxRetryBackoff.compareTo(retryBackoff) >= 0;
        }

    }

}
