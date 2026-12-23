package com.tereshkevich.senlatakehometest.dto.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BinanceAvgPriceResponse(String price, String mins) {
}
