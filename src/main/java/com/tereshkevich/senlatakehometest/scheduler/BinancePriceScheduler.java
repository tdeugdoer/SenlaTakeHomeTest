package com.tereshkevich.senlatakehometest.scheduler;

import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.exception.client.BinanceClientException;
import com.tereshkevich.senlatakehometest.service.PriceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;

/**
 * Polls Binance for the configured symbol average price and stores it.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "binance.scheduler", name = "enabled", havingValue = "true", matchIfMissing = true)
public class BinancePriceScheduler {

    private final BinanceClient binanceClient;
    private final PriceService priceService;
    private final BinanceProperties properties;

    /**
     * Fetches the current average price for the configured symbol and saves it.
     * Failures are caught and do not stop the scheduler.
     */
    @Scheduled(fixedDelayString = "${binance.poll-interval}")
    public void poll() {
        String symbol = properties.symbol();
        try {
            BigDecimal price = binanceClient.fetchAvgPrice(symbol);
            Price saved = priceService.savePrice(symbol, price);
            log.info("Saved Binance average price for {}: {} (fetchedAt={})",
                    symbol, price, saved.getFetchedAt());
        } catch (BinanceClientException | RestClientException ex) {
            log.warn("Failed to poll Binance average price for {}: {}", symbol, ex.getMessage());
        } catch (Exception ex) {
            log.error("Failed to poll Binance average price for {}", symbol, ex);
        }
    }

}
