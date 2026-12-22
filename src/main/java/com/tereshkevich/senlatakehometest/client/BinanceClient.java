package com.tereshkevich.senlatakehometest.client;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.tereshkevich.senlatakehometest.config.BinanceProperties;

/**
 * HTTP client for Binance {@code /api/v3/avgPrice} with timeouts and bounded retries.
 */
@Component
public class BinanceClient {

    private static final Logger log = LoggerFactory.getLogger(BinanceClient.class);

    private static final String AVG_PRICE_PATH = "/api/v3/avgPrice";
    private static final int MAX_BACKOFF_SHIFT = 30;

    private final RestClient restClient;
    private final BinanceProperties properties;
    private final Sleeper sleeper;
    private final Clock clock;

    public BinanceClient(RestClient binanceRestClient, BinanceProperties properties, Sleeper sleeper, Clock clock) {
        this.restClient = binanceRestClient;
        this.properties = properties;
        this.sleeper = sleeper;
        this.clock = clock;
    }

    /**
     * Requests the current average price for the given symbol.
     *
     * @throws BinanceClientException when the request fails after all attempts or with a non-retryable error
     */
    public BigDecimal fetchAvgPrice(String symbol) {
        BinanceProperties.Client clientProperties = properties.client();
        int maxAttempts = Math.max(1, clientProperties.maxAttempts());

        for (int attempt = 1; attempt < maxAttempts; attempt++) {
            try {
                return requestAvgPrice(symbol);
            } catch (BinanceClientException ex) {
                if (!ex.isRetryable()) {
                    log.error("Binance avgPrice request for symbol {} failed: {}", symbol, ex.getMessage(), ex);
                    throw ex;
                }
                Duration delay = resolveDelay(ex, clientProperties, attempt);
                log.warn("Binance avgPrice request for symbol {} failed on attempt {}/{}: {}. Retrying after {}",
                        symbol, attempt, maxAttempts, ex.getMessage(), delay, ex);
                sleep(delay);
            }
        }
        // Финальная попытка: без повторов, исключение пробрасывается планировщику.
        try {
            return requestAvgPrice(symbol);
        } catch (BinanceClientException ex) {
            log.error("Binance avgPrice request for symbol {} failed after {} attempt(s): {}", symbol, maxAttempts,
                    ex.getMessage(), ex);
            throw ex;
        }
    }

    private BigDecimal requestAvgPrice(String symbol) {
        BinanceAvgPriceResponse response;
        try {
            response = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path(AVG_PRICE_PATH)
                            .queryParam("symbol", symbol)
                            .build())
                    .retrieve()
                    .body(BinanceAvgPriceResponse.class);
        } catch (RestClientResponseException ex) {
            throw translateHttpError(symbol, ex);
        } catch (ResourceAccessException ex) {
            throw BinanceClientException.retryable(
                    "Binance request failed due to network error or timeout", null, null, ex);
        } catch (RestClientException ex) {
            throw BinanceClientException.nonRetryable(
                    "Failed to read Binance response", null, ex);
        }

        if (response == null || response.price() == null || response.price().isBlank()) {
            throw BinanceClientException.nonRetryable(
                    "Binance response does not contain an average price", null, null);
        }
        try {
            return new BigDecimal(response.price().trim());
        } catch (NumberFormatException ex) {
            throw BinanceClientException.nonRetryable(
                    "Binance response contains an invalid average price", null, ex);
        }
    }

    private BinanceClientException translateHttpError(String symbol, RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        if (status == 429) {
            String retryAfterHeader = ex.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER);
            Duration retryAfter = RetryAfterParser.parse(
                            retryAfterHeader, clock.instant(), properties.client().maxRetryAfter())
                    .orElse(null);
            return BinanceClientException.retryable(
                    "Binance responded with 429 Too Many Requests", status, retryAfter, ex);
        }
        if (ex.getStatusCode().is5xxServerError()) {
            return BinanceClientException.retryable(
                    "Binance responded with " + status + " server error", status, null, ex);
        }
        return BinanceClientException.nonRetryable(
                "Binance responded with " + status + " client error for symbol " + symbol, status, ex);
    }

    private static Duration resolveDelay(BinanceClientException ex, BinanceProperties.Client clientProperties,
                                         int attempt) {
        if (ex.getRetryAfter() != null) {
            Duration maxRetryAfter = clientProperties.maxRetryAfter();
            if (maxRetryAfter != null && ex.getRetryAfter().compareTo(maxRetryAfter) > 0) {
                return maxRetryAfter;
            }
            return ex.getRetryAfter();
        }
        Duration retryBackoff = clientProperties.retryBackoff();
        Duration maxRetryBackoff = clientProperties.maxRetryBackoff();
        int shift = Math.min(attempt - 1, MAX_BACKOFF_SHIFT);
        Duration delay = retryBackoff.multipliedBy(1L << shift);
        // Защитно: null, нулевой или отрицательный maxRetryBackoff означают "без ограничения".
        if (maxRetryBackoff != null && maxRetryBackoff.isPositive() && delay.compareTo(maxRetryBackoff) > 0) {
            return maxRetryBackoff;
        }
        return delay;
    }

    private void sleep(Duration delay) {
        try {
            sleeper.sleep(delay);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw BinanceClientException.nonRetryable(
                    "Interrupted while waiting before retrying Binance request", null, ex);
        }
    }
}
