package com.tereshkevich.senlatakehometest.scheduler;

import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.client.BinanceRateLimiter;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.exception.client.BinanceClientException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

/**
 * Loads and periodically refreshes Binance rate limits from {@code GET /api/v3/exchangeInfo}.
 * The first load happens immediately after startup in a background scheduler thread.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "binance.client", name = "limits-refresh-enabled", havingValue = "true", matchIfMissing = true)
public class BinanceLimitsService {

    private static final String REQUEST_WEIGHT = "REQUEST_WEIGHT";
    private static final String MINUTE_INTERVAL = "MINUTE";

    private final BinanceClient binanceClient;
    private final BinanceRateLimiter rateLimiter;
    private final BinanceProperties properties;

    /**
     * Loads the current {@code REQUEST_WEIGHT} per-minute limit from Binance and updates
     * the rate limiter. The previous limit is kept if the data is unavailable.
     */
    @Scheduled(fixedDelayString = "${binance.client.limits-refresh-interval:PT3H}")
    void refresh() {
        try {
            binanceClient.fetchExchangeInfo(properties.symbol())
                    .findRequestWeightPerMinuteLimit()
                    .ifPresentOrElse(
                            limit -> {
                                rateLimiter.configureLimit(limit);
                                log.info("Loaded Binance {} {} limit: {}", REQUEST_WEIGHT, MINUTE_INTERVAL, limit);
                            },
                            () -> log.warn("Valid {} {} rate limit not found in exchangeInfo; keeping previous limit",
                                    REQUEST_WEIGHT, MINUTE_INTERVAL));
        } catch (BinanceClientException | RestClientException ex) {
            log.warn("Failed to load Binance exchangeInfo rate limits: {}", ex.getMessage());
        } catch (Exception ex) {
            log.error("Failed to load Binance exchangeInfo rate limits", ex);
        }
    }

}
