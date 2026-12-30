package com.tereshkevich.senlatakehometest.dto.client;

import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

public record BinanceExchangeInfoResponse(List<RateLimit> rateLimits) {

    private static final String REQUEST_WEIGHT = "REQUEST_WEIGHT";
    private static final String MINUTE_INTERVAL = "MINUTE";

    public record RateLimit(String rateLimitType, String interval, int limit) {
    }

    /**
     * Returns the first positive {@code REQUEST_WEIGHT} per-minute {@code limit} declared in the response.
     * Null entries and a null list are ignored.
     *
     * @return the positive per-minute request weight limit, or empty when none is declared
     */
    public OptionalInt findRequestWeightPerMinuteLimit() {
        if (rateLimits == null) {
            return OptionalInt.empty();
        }
        return rateLimits.stream()
                .filter(Objects::nonNull)
                .filter(rateLimit -> REQUEST_WEIGHT.equals(rateLimit.rateLimitType())
                        && MINUTE_INTERVAL.equals(rateLimit.interval())
                        && rateLimit.limit() > 0)
                .mapToInt(RateLimit::limit)
                .findFirst();
    }

}
