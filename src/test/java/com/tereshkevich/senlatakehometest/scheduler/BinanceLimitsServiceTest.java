package com.tereshkevich.senlatakehometest.scheduler;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.client.BinanceRateLimiter;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.dto.client.BinanceExchangeInfoResponse;
import com.tereshkevich.senlatakehometest.dto.client.BinanceExchangeInfoResponse.RateLimit;
import com.tereshkevich.senlatakehometest.exception.client.BinanceClientException;

@ExtendWith(MockitoExtension.class)
class BinanceLimitsServiceTest {

    private static final String SYMBOL = "BNBUSDT";

    @Mock
    private BinanceClient binanceClient;

    @Mock
    private BinanceRateLimiter rateLimiter;

    private BinanceLimitsService service;

    @BeforeEach
    void setUp() {
        BinanceProperties properties = new BinanceProperties(
                Duration.ofSeconds(30),
                SYMBOL,
                "https://api.binance.com",
                new BinanceProperties.Scheduler(false),
                new BinanceProperties.Client(
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(5),
                        3,
                        Duration.ofMillis(500),
                        Duration.ofSeconds(10),
                        Duration.ofHours(3),
                        false,
                        90));
        service = new BinanceLimitsService(binanceClient, rateLimiter, properties);
    }

    @Test
    void givenExchangeInfoWithRequestWeightMinuteLimit_whenRefresh_thenConfiguresRateLimiter() {
        when(binanceClient.fetchExchangeInfo(SYMBOL)).thenReturn(new BinanceExchangeInfoResponse(List.of(
                new RateLimit("REQUEST_WEIGHT", "HOUR", 1200),
                new RateLimit("REQUEST_WEIGHT", "MINUTE", 0),
                new RateLimit("ORDERS", "MINUTE", 100),
                new RateLimit("REQUEST_WEIGHT", "MINUTE", 6000))));

        service.refresh();

        verify(binanceClient).fetchExchangeInfo(SYMBOL);
        verify(rateLimiter).configureLimit(6000);
        verifyNoMoreInteractions(rateLimiter);
    }

    @Test
    void givenExchangeInfoWithoutValidLimit_whenRefresh_thenKeepsPreviousLimit() {
        when(binanceClient.fetchExchangeInfo(SYMBOL)).thenReturn(new BinanceExchangeInfoResponse(List.of(
                new RateLimit("REQUEST_WEIGHT", "HOUR", 1200),
                new RateLimit("REQUEST_WEIGHT", "MINUTE", 0),
                new RateLimit("ORDERS", "MINUTE", 100))));

        service.refresh();

        verify(binanceClient).fetchExchangeInfo(SYMBOL);
        verifyNoInteractions(rateLimiter);
    }

    @Test
    void givenBinanceClientException_whenRefresh_thenSwallowsAndKeepsPreviousLimit() {
        when(binanceClient.fetchExchangeInfo(SYMBOL))
                .thenThrow(new BinanceClientException("Binance returned an empty response"));

        assertThatCode(() -> service.refresh()).doesNotThrowAnyException();

        verify(binanceClient).fetchExchangeInfo(SYMBOL);
        verifyNoInteractions(rateLimiter);
    }

}
