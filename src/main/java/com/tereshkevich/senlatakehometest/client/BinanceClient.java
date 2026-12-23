package com.tereshkevich.senlatakehometest.client;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import com.tereshkevich.senlatakehometest.dto.client.BinanceAvgPriceResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.retry.RetryOperations;
import org.springframework.retry.backoff.BackOffInterruptedException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.tereshkevich.senlatakehometest.config.BinanceProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * HTTP client for Binance {@code /api/v3/avgPrice} with timeouts and bounded retries.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BinanceClient {

    private final BinanceApiClient apiClient;
    private final BinanceProperties properties;
    private final Clock clock;
    private final RetryOperations retryOperations;

    /**
     * Requests the current average price for the given symbol.
     *
     * @throws BinanceClientException when the request fails after all attempts or with a non-retryable error
     */
    public BigDecimal fetchAvgPrice(String symbol) {
        AtomicInteger attempts = new AtomicInteger();
        try {
            return retryOperations.execute(context -> {
                attempts.incrementAndGet();
                return requestAvgPrice(symbol);
            });
        } catch (BinanceClientException ex) {
            log.warn("Binance avgPrice request for symbol {} failed after {} attempt(s): {}", symbol,
                    attempts.get(), ex.getMessage());
            log.debug("Binance avgPrice failure details for symbol {}", symbol, ex);
            throw ex;
        } catch (BackOffInterruptedException ex) {
            Thread.currentThread().interrupt();
            BinanceClientException interrupted = BinanceClientException.nonRetryable(
                    "Interrupted while waiting before retrying Binance request", null, ex);
            log.warn("Binance avgPrice request for symbol {} failed after {} attempt(s): {}",
                    symbol, attempts.get(), interrupted.getMessage());
            log.debug("Binance avgPrice failure details for symbol {}", symbol, interrupted);
            throw interrupted;
        }
    }

    private BigDecimal requestAvgPrice(String symbol) {
        BinanceAvgPriceResponse response;
        try {
            response = apiClient.getAvgPrice(symbol);
        } catch (RestClientResponseException ex) {
            throw translateHttpError(symbol, ex);
        } catch (ResourceAccessException ex) {
            throw BinanceClientException.retryable(
                    "Binance request failed due to network error or timeout", null, null, ex);
        } catch (HttpMessageConversionException ex) {
            throw BinanceClientException.nonRetryable(
                    "Failed to read Binance response", null, ex);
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
}
