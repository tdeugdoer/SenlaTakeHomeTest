package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonFormat;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Average price over the requested period")
public record AveragePriceResponse(
        @Schema(type = "string",
                description = "Arithmetic mean with scale 8, rounded HALF_UP, serialized as a plain decimal string",
                example = "610.12345679")
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal averagePrice
) {
}
