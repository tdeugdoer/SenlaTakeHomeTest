package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;
import java.time.Instant;

import tools.jackson.databind.annotation.JsonSerialize;

public record PriceResponse(
        String symbol,
        @JsonSerialize(using = PlainBigDecimalSerializer.class) BigDecimal price,
        Instant fetchedAt
) {
}
