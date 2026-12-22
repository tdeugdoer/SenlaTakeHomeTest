package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;
import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.annotation.JsonSerialize;

@Schema(description = "Stored average price record")
public record PriceResponse(
        @Schema(description = "Trading pair", example = "BNBUSDT") String symbol,
        @Schema(type = "string", description = "Average price serialized as a plain decimal string",
                example = "612.34500000")
        @JsonSerialize(using = PlainBigDecimalSerializer.class) BigDecimal price,
        @Schema(description = "Time the price was fetched (UTC)", example = "2026-09-30T12:00:00Z")
        Instant fetchedAt
) {
}
