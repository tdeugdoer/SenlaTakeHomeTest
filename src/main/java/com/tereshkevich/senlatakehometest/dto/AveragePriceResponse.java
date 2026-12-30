package com.tereshkevich.senlatakehometest.dto;

import java.math.BigDecimal;

public record AveragePriceResponse(
        BigDecimal averagePrice
) {
}
