package com.tereshkevich.senlatakehometest.client;

import com.tereshkevich.senlatakehometest.dto.client.BinanceAvgPriceResponse;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

@HttpExchange
public interface BinanceApiClient {

    @GetExchange("/api/v3/avgPrice")
    BinanceAvgPriceResponse getAvgPrice(@RequestParam("symbol") String symbol);

}
