package com.tereshkevich.senlatakehometest.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BinanceAvgPriceResponse(String price, String mins) {
}
