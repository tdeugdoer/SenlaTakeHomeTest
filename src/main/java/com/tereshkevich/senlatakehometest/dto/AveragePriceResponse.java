package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;

import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.annotation.JsonSerialize;

@Schema(description = "Average price over the requested period")
public record AveragePriceResponse(
        @Schema(type = "string",
                description = "Arithmetic mean with scale 8, rounded HALF_UP, serialized as a plain decimal string",
                example = "610.12345679")
        @JsonSerialize(using = PlainBigDecimalSerializer.class) BigDecimal averagePrice
) {
}
