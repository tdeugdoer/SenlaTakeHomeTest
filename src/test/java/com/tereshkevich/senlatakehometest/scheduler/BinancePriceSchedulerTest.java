package com.tereshkevich.senlatakehometest.scheduler;

import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.exception.client.BinanceClientException;
import com.tereshkevich.senlatakehometest.service.PriceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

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
                        Duration.ofHours(3),
                        false,
                        90));
        scheduler = new BinancePriceScheduler(binanceClient, priceService, properties);
    }

    @Test
    void givenConfiguredSymbolAndAvailablePrice_whenPoll_thenFetchesAveragePriceAndSavesIt() {
        when(binanceClient.fetchAvgPrice(SYMBOL)).thenReturn(PRICE_VALUE);
        when(priceService.savePrice(SYMBOL, PRICE_VALUE))
                .thenReturn(new Price(SYMBOL, PRICE_VALUE, FETCHED_AT));

        assertThatCode(() -> scheduler.poll()).doesNotThrowAnyException();

        verify(binanceClient).fetchAvgPrice(SYMBOL);
        verify(priceService).savePrice(SYMBOL, PRICE_VALUE);
        verifyNoMoreInteractions(binanceClient, priceService);
    }

    @Test
    void givenBinanceClientException_whenPoll_thenSwallowsExceptionAndDoesNotSave() {
        when(binanceClient.fetchAvgPrice(SYMBOL))
                .thenThrow(new BinanceClientException("Binance response does not contain an average price"));

        assertThatCode(() -> scheduler.poll()).doesNotThrowAnyException();

        verify(binanceClient).fetchAvgPrice(SYMBOL);
        verifyNoInteractions(priceService);
    }

}
