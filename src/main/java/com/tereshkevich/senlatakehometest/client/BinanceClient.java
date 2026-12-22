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
    private static final Duration MAX_DURATION = Duration.ofSeconds(Long.MAX_VALUE);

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
            return capNonNegative(ex.getRetryAfter(), clientProperties.maxRetryAfter());
        }
        Duration base = normalizeNonNegative(clientProperties.retryBackoff());
        if (base.isZero()) {
            return Duration.ZERO;
        }
        // Семантика maxRetryBackoff: null или отрицательное значение — "без ограничения";
        // ноль и положительное значение — верхняя граница задержки (PT0S означает нулевую задержку).
        Duration maxRetryBackoff = clientProperties.maxRetryBackoff();
        Duration cap = maxRetryBackoff != null && !maxRetryBackoff.isNegative() ? maxRetryBackoff : null;
        if (cap != null && cap.isZero()) {
            return Duration.ZERO;
        }
        int shift = Math.min(Math.max(attempt - 1, 0), MAX_BACKOFF_SHIFT);
        long factor = 1L << shift;
        if (cap != null) {
            // Проверка до умножения исключает переполнение и сразу возвращает cap, если задержка его превысит.
            if (base.compareTo(cap.dividedBy(factor)) > 0) {
                return cap;
            }
            return base.multipliedBy(factor);
        }
        try {
            return base.multipliedBy(factor);
        } catch (ArithmeticException ex2) {
            // Без cap и при переполнении Duration возвращаем максимально представимое значение.
            return MAX_DURATION;
        }
    }

    private static Duration capNonNegative(Duration delay, Duration maxDelay) {
        Duration normalized = normalizeNonNegative(delay);
        if (maxDelay != null && !maxDelay.isNegative() && normalized.compareTo(maxDelay) > 0) {
            return maxDelay;
        }
        return normalized;
    }

    private static Duration normalizeNonNegative(Duration duration) {
        return duration == null || duration.isNegative() ? Duration.ZERO : duration;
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
