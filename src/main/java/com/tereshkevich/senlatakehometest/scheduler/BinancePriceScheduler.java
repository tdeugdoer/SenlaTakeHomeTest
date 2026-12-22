package com.tereshkevich.senlatakehometest.scheduler;

import java.math.BigDecimal;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.client.BinanceClientException;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.service.PriceService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "binance.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class BinancePriceScheduler {

    private final BinanceClient binanceClient;
    private final PriceService priceService;
    private final BinanceProperties properties;

    /**
     * Polls Binance on a fixed delay. The delay is taken from the already bound
     * {@link BinanceProperties#pollInterval()} (exposed as the {@code binancePollInterval} bean
     * by {@code AppConfig}) instead of a raw property placeholder in the annotation.
     */
    @Scheduled(fixedDelayString = "#{@binancePollInterval.toMillis()}")
    public void poll() {
        String symbol = properties.symbol();
        try {
            BigDecimal price = binanceClient.fetchAvgPrice(symbol);
            Price saved = priceService.savePrice(symbol, price);
            log.info("Saved Binance average price for {}: {} (fetchedAt={})",
                    symbol, price, saved.getFetchedAt());
        } catch (BinanceClientException ex) {
            // Expected external failure (network, timeouts, rate limits): BinanceClient already logs
            // the details at WARN, so avoid duplicate WARN here. Keep the scheduler alive for the next tick.
            log.debug("Failed to poll Binance average price for {}: {}", symbol, ex.getMessage());
        } catch (Exception ex) {
            log.error("Failed to poll Binance average price for {}", symbol, ex);
        }
    }
}
