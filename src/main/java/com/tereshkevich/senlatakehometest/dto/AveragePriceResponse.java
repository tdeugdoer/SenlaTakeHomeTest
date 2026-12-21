package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonFormat;

public record AveragePriceResponse(
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal averagePrice
) {
}
