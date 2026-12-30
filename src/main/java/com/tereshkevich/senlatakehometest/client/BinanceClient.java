package com.tereshkevich.senlatakehometest.client;

import com.tereshkevich.senlatakehometest.dto.client.BinanceAvgPriceResponse;
import com.tereshkevich.senlatakehometest.dto.client.BinanceExchangeInfoResponse;
import com.tereshkevich.senlatakehometest.exception.client.BinanceClientException;
import lombok.RequiredArgsConstructor;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.retry.RetryOperations;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.util.function.Supplier;

@Component
@RequiredArgsConstructor
public class BinanceClient {

    private final RestClient binanceRestClient;
    private final RetryOperations retryOperations;

    /**
     * Requests the current average price for the given symbol.
     *
     * @throws BinanceClientException when the response does not contain a valid average price
     */
    public BigDecimal fetchAvgPrice(String symbol) {
        return execute(() -> binanceRestClient.get()
                .uri("/api/v3/avgPrice?symbol={symbol}", symbol)
                .retrieve()
                .body(BinanceAvgPriceResponse.class))
                .price();
    }

    /**
     * Requests exchange metadata for the given symbol, including the current rate limits.
     */
    public BinanceExchangeInfoResponse fetchExchangeInfo(String symbol) {
        return execute(() -> binanceRestClient.get()
                .uri("/api/v3/exchangeInfo?symbol={symbol}&showPermissionSets=false", symbol)
                .retrieve()
                .body(BinanceExchangeInfoResponse.class));
    }

    private <T> T execute(Supplier<T> request) {
        try {
            T result = retryOperations.execute(context -> request.get());
            if (result == null) {
                throw new BinanceClientException("Binance returned an empty response");
            }
            return result;
        } catch (HttpMessageConversionException ex) {
            throw translateConversionException(ex);
        } catch (RestClientException ex) {
            if (ex.getCause() instanceof HttpMessageConversionException conversionEx) {
                throw translateConversionException(conversionEx);
            }
            throw ex;
        }
    }

    private BinanceClientException translateConversionException(HttpMessageConversionException ex) {
        if (NestedExceptionUtils.getMostSpecificCause(ex) instanceof BinanceClientException clientException) {
            return clientException;
        }
        return new BinanceClientException("Binance response contains an invalid payload", ex);
    }

}
