package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * Stored average price record.
 *
 * @param symbol    trading pair
 * @param price     average price serialized as a plain decimal string
 * @param fetchedAt time the price was fetched (UTC)
 */
public record PriceResponse(
        String symbol,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal price,
        Instant fetchedAt
) {
}
