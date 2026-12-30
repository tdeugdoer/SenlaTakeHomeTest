package com.tereshkevich.senlatakehometest.dto;

import com.tereshkevich.senlatakehometest.entity.Price;

import java.time.Instant;

public record PriceResponse(
        String symbol,
        String price,
        Instant fetchedAt
) {

    public static PriceResponse from(Price price) {
        return new PriceResponse(
                price.getSymbol(),
                price.getPrice().toPlainString(),
                price.getFetchedAt());
    }

}
