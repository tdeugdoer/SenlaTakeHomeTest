package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonFormat;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Stored average price record")
public record PriceResponse(
        @Schema(description = "Trading pair", example = "BNBUSDT") String symbol,
        @Schema(type = "string", description = "Average price serialized as a plain decimal string",
                example = "612.34500000")
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal price,
        @Schema(description = "Time the price was fetched (UTC)", example = "2026-09-30T12:00:00Z")
        Instant fetchedAt
) {
}
