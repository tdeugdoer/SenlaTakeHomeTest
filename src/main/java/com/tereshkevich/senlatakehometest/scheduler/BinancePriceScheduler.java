package com.tereshkevich.senlatakehometest.scheduler;

import java.math.BigDecimal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.service.PriceService;

@Component
@ConditionalOnProperty(prefix = "binance.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class BinancePriceScheduler {

    private static final Logger log = LoggerFactory.getLogger(BinancePriceScheduler.class);

    private final BinanceClient binanceClient;
    private final PriceService priceService;
    private final BinanceProperties properties;

    public BinancePriceScheduler(BinanceClient binanceClient, PriceService priceService,
                                 BinanceProperties properties) {
        this.binanceClient = binanceClient;
        this.priceService = priceService;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${binance.poll-interval}")
    public void poll() {
        String symbol = properties.symbol();
        try {
            BigDecimal price = binanceClient.fetchAvgPrice(symbol);
            Price saved = priceService.savePrice(symbol, price);
            log.info("Saved Binance average price for {}: {} (fetchedAt={})",
                    symbol, price, saved.getFetchedAt());
        } catch (Exception ex) {
            log.error("Failed to poll Binance average price for {}: {}", symbol, ex.getMessage());
        }
    }
}
