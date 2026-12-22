package com.tereshkevich.senlatakehometest.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.client.BinanceClientException;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.service.PriceService;

@ExtendWith(MockitoExtension.class)
class BinancePriceSchedulerTest {

    private static final String SYMBOL = "BNBUSDT";
    private static final BigDecimal PRICE_VALUE = new BigDecimal("612.34500000");
    private static final Instant FETCHED_AT = Instant.parse("2026-09-30T12:00:00Z");

    @Mock
    private BinanceClient binanceClient;

    @Mock
    private PriceService priceService;

    private BinancePriceScheduler scheduler;

    @BeforeEach
    void setUp() {
        BinanceProperties properties = new BinanceProperties(
                Duration.ofSeconds(30),
                SYMBOL,
                "https://api.binance.com",
                new BinanceProperties.Scheduler(true),
                new BinanceProperties.Client(
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(5),
                        3,
                        Duration.ofMillis(500),
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(10)));
        scheduler = new BinancePriceScheduler(binanceClient, priceService, properties);
    }

    @Test
    void pollSavesPriceOnceOnSuccess() {
        when(binanceClient.fetchAvgPrice(SYMBOL)).thenReturn(PRICE_VALUE);
        when(priceService.savePrice(SYMBOL, PRICE_VALUE))
                .thenReturn(new Price(SYMBOL, PRICE_VALUE, FETCHED_AT));

        assertThatCode(() -> scheduler.poll()).doesNotThrowAnyException();

        verify(binanceClient).fetchAvgPrice(SYMBOL);
        verify(priceService).savePrice(SYMBOL, PRICE_VALUE);
        verifyNoMoreInteractions(binanceClient, priceService);
    }

    @Test
    void pollSwallowsClientExceptionAndDoesNotSave() {
        when(binanceClient.fetchAvgPrice(SYMBOL))
                .thenThrow(BinanceClientException.retryable("Binance responded with 500 server error", 500, null, null));

        assertThatCode(() -> scheduler.poll()).doesNotThrowAnyException();

        verify(binanceClient).fetchAvgPrice(SYMBOL);
        verifyNoInteractions(priceService);
    }

    @Test
    void pollSwallowsUnexpectedRuntimeExceptionFromClient() {
        when(binanceClient.fetchAvgPrice(SYMBOL)).thenThrow(new IllegalStateException("boom"));

        assertThatCode(() -> scheduler.poll()).doesNotThrowAnyException();

        verify(priceService, never()).savePrice(any(), any());
    }

    @Test
    void pollSwallowsDatabaseException() {
        when(binanceClient.fetchAvgPrice(SYMBOL)).thenReturn(PRICE_VALUE);
        when(priceService.savePrice(SYMBOL, PRICE_VALUE))
                .thenThrow(new RuntimeException("database is unavailable"));

        assertThatCode(() -> scheduler.poll()).doesNotThrowAnyException();

        verify(priceService).savePrice(SYMBOL, PRICE_VALUE);
        verifyNoMoreInteractions(priceService);
    }

    @Test
    void pollUsesSymbolFromProperties() {
        BinanceProperties properties = new BinanceProperties(
                Duration.ofSeconds(30),
                "ETHUSDT",
                "https://api.binance.com",
                new BinanceProperties.Scheduler(true),
                new BinanceProperties.Client(
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(5),
                        3,
                        Duration.ofMillis(500),
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(10)));
        BinancePriceScheduler customScheduler =
                new BinancePriceScheduler(binanceClient, priceService, properties);
        when(binanceClient.fetchAvgPrice("ETHUSDT")).thenReturn(PRICE_VALUE);
        when(priceService.savePrice("ETHUSDT", PRICE_VALUE))
                .thenReturn(new Price("ETHUSDT", PRICE_VALUE, FETCHED_AT));

        customScheduler.poll();

        verify(binanceClient).fetchAvgPrice("ETHUSDT");
        verify(priceService).savePrice("ETHUSDT", PRICE_VALUE);
    }
}
