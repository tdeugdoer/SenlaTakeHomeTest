package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * Average price over the requested period.
 *
 * @param averagePrice arithmetic mean with scale 8, rounded HALF_UP,
 *                     serialized as a plain decimal string
 */
public record AveragePriceResponse(
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal averagePrice
) {
}
