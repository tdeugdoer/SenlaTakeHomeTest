package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;

import tools.jackson.databind.annotation.JsonSerialize;

public record AveragePriceResponse(
        @JsonSerialize(using = PlainBigDecimalSerializer.class) BigDecimal averagePrice
) {
}
