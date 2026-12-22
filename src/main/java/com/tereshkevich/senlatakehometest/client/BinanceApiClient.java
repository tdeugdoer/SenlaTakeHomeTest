package com.tereshkevich.senlatakehometest.client;

import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * Declarative HTTP interface for Binance public market endpoints.
 * The proxy is registered by {@code @ImportHttpServices} and configured in
 * {@code BinanceClientConfig}.
 */
@HttpExchange
public interface BinanceApiClient {

    @GetExchange("/api/v3/avgPrice")
    BinanceAvgPriceResponse getAvgPrice(@RequestParam("symbol") String symbol);
}
