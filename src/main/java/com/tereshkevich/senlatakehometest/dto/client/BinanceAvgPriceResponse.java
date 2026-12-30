package com.tereshkevich.senlatakehometest.dto.client;

import com.tereshkevich.senlatakehometest.exception.client.BinanceClientException;

import java.math.BigDecimal;

public record BinanceAvgPriceResponse(BigDecimal price) {

    public BinanceAvgPriceResponse {
        if (price == null) {
            throw new BinanceClientException("Binance response does not contain an average price");
        }
        if (price.signum() <= 0) {
            throw new BinanceClientException("Binance response contains a non-positive average price");
        }
    }

}
