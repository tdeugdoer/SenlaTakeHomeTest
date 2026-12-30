package com.tereshkevich.senlatakehometest.service;

import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.dto.AveragePriceResponse;
import com.tereshkevich.senlatakehometest.dto.PricePageResponse;
import com.tereshkevich.senlatakehometest.dto.PriceResponse;
import com.tereshkevich.senlatakehometest.dto.TrendResponse;
import com.tereshkevich.senlatakehometest.dto.TrendResponse.Trend;
import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.exception.InvalidRequestException;
import com.tereshkevich.senlatakehometest.exception.PriceNotFoundException;
import com.tereshkevich.senlatakehometest.repository.PriceRepository;
import com.tereshkevich.senlatakehometest.repository.PriceRepository.PriceAggregate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PriceServiceTest {

    private static final String SYMBOL = "BNBUSDT";
    private static final Instant FIXED_NOW = Instant.parse("2026-09-30T12:00:00.987654321Z");
    private static final Instant FIXED_NOW_TRUNCATED = Instant.parse("2026-09-30T12:00:00Z");
    private static final Instant FROM = Instant.parse("2026-09-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-09-30T23:59:59Z");

    @Mock
    private PriceRepository priceRepository;

    private PriceService priceService;

    private static void assertReadOnlyIsolation(Method method, Isolation expectedIsolation) {
        Transactional transactional = method.getAnnotation(Transactional.class);
        assertThat(transactional).as("@Transactional on %s", method.getName()).isNotNull();
        assertThat(transactional.readOnly()).as("readOnly on %s", method.getName()).isTrue();
        assertThat(transactional.isolation()).as("isolation on %s", method.getName()).isEqualTo(expectedIsolation);
    }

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
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        priceService = new PriceService(priceRepository, properties, clock);
    }

    @Test
    void givenAggregatedSumAndCount_whenGetAverage_thenDividesAndRoundsHalfUpToScale8() {
        when(priceRepository.aggregatePrice(SYMBOL, FROM, TO))
                .thenReturn(new PriceAggregate(2, new BigDecimal("1220.24691357")),
                        new PriceAggregate(3, new BigDecimal("100.00000000")));

        AveragePriceResponse first = priceService.getAverage(FROM, TO);
        assertThat(first.averagePrice().toPlainString()).isEqualTo("610.12345679");
        assertThat(first.averagePrice().scale()).isEqualTo(8);

        AveragePriceResponse second = priceService.getAverage(FROM, TO);
        assertThat(second.averagePrice().toPlainString()).isEqualTo("33.33333333");

        verify(priceRepository, times(2)).aggregatePrice(SYMBOL, FROM, TO);
    }

    @Test
    void givenEmptyPeriod_whenGetAverage_thenThrowsPriceNotFound() {
        when(priceRepository.aggregatePrice(SYMBOL, FROM, TO))
                .thenReturn(new PriceAggregate(0, null));

        assertThatThrownBy(() -> priceService.getAverage(FROM, TO))
                .isInstanceOf(PriceNotFoundException.class)
                .hasMessageContaining(SYMBOL);
    }

    @Test
    void givenIncreasingPricesOnDifferentUtcDays_whenGetTrend_thenReturnsUpwardWithUtcDates() {
        Price earliest = new Price(SYMBOL, new BigDecimal("100.00000000"), Instant.parse("2026-09-01T23:30:00Z"));
        Price latest = new Price(SYMBOL, new BigDecimal("110.00000000"), Instant.parse("2026-09-02T00:30:00Z"));
        stubTrend(earliest, latest);

        TrendResponse response = priceService.getTrend(FROM, TO);

        assertThat(response.symbol()).isEqualTo(SYMBOL);
        assertThat(response.startDate()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(response.endDate()).isEqualTo(LocalDate.of(2026, 9, 2));
        assertThat(response.trend()).isEqualTo(Trend.UPWARD);
    }

    @Test
    void givenLatestPriceBelowEarliest_whenGetTrend_thenReturnsDownward() {
        Price earliest = new Price(SYMBOL, new BigDecimal("200.00000000"), Instant.parse("2026-09-01T00:00:00Z"));
        Price latest = new Price(SYMBOL, new BigDecimal("199.99999999"), Instant.parse("2026-09-30T23:59:59Z"));
        stubTrend(earliest, latest);

        TrendResponse response = priceService.getTrend(FROM, TO);

        assertThat(response.trend()).isEqualTo(Trend.DOWNWARD);
        assertThat(response.startDate()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(response.endDate()).isEqualTo(LocalDate.of(2026, 9, 30));
    }

    @Test
    void givenEqualPricesWithDifferentScale_whenGetTrend_thenReturnsFlat() {
        Price earliest = new Price(SYMBOL, new BigDecimal("100.0"), Instant.parse("2026-09-01T00:00:00Z"));
        Price latest = new Price(SYMBOL, new BigDecimal("100.00000000"), Instant.parse("2026-09-30T00:00:00Z"));
        stubTrend(earliest, latest);

        TrendResponse response = priceService.getTrend(FROM, TO);

        assertThat(response.trend()).isEqualTo(Trend.FLAT);
    }

    @Test
    void givenEmptyPeriod_whenGetTrend_thenThrowsPriceNotFound() {
        when(priceRepository.findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(SYMBOL, FROM, TO))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> priceService.getTrend(FROM, TO))
                .isInstanceOf(PriceNotFoundException.class)
                .hasMessageContaining(SYMBOL);
    }

    @Test
    void givenSingleRecord_whenGetTrend_thenThrowsPriceNotFound() {
        Price only = new Price(SYMBOL, new BigDecimal("100.00000000"), Instant.parse("2026-09-10T00:00:00Z"));
        stubTrend(only, only);

        assertThatThrownBy(() -> priceService.getTrend(FROM, TO))
                .isInstanceOf(PriceNotFoundException.class)
                .hasMessageContaining(SYMBOL);
    }

    @Test
    void givenStoredPrices_whenGetPrices_thenReturnsRequestedPageWithMetadataAndDescendingSort() {
        Price newest = new Price(SYMBOL, new BigDecimal("120.00000000"), Instant.parse("2026-09-30T10:00:00Z"));
        Price older = new Price(SYMBOL, new BigDecimal("110.00000000"), Instant.parse("2026-09-20T10:00:00Z"));

        when(priceRepository.findBySymbolAndFetchedAtBetween(eq(SYMBOL), eq(FROM), eq(TO), any(Pageable.class)))
                .thenAnswer(invocation -> {
                    Pageable pageable = invocation.getArgument(3);
                    return new PageImpl<>(List.of(newest, older), pageable, 5);
                });

        PricePageResponse response = priceService.getPrices(FROM, TO, 0, 2);

        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(2);
        assertThat(response.totalElements()).isEqualTo(5);
        assertThat(response.hasNext()).isTrue();
        assertThat(response.items()).containsExactly(
                new PriceResponse(SYMBOL, "120.00000000", Instant.parse("2026-09-30T10:00:00Z")),
                new PriceResponse(SYMBOL, "110.00000000", Instant.parse("2026-09-20T10:00:00Z")));

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(priceRepository).findBySymbolAndFetchedAtBetween(eq(SYMBOL), eq(FROM), eq(TO), captor.capture());
        Pageable pageable = captor.getValue();
        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(2);
        assertThat(pageable.getSort().stream().map(Sort.Order::getProperty).toList())
                .containsExactly("fetchedAt", "id");
        assertThat(Objects.requireNonNull(pageable.getSort().getOrderFor("fetchedAt")).getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(Objects.requireNonNull(pageable.getSort().getOrderFor("id")).getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void givenNoDataInPeriod_whenGetPrices_thenReturnsEmptyPage() {
        when(priceRepository.findBySymbolAndFetchedAtBetween(eq(SYMBOL), eq(FROM), eq(TO), any(Pageable.class)))
                .thenAnswer(invocation -> Page.empty(invocation.getArgument(3)));

        PricePageResponse response = priceService.getPrices(FROM, TO, 0, 20);

        assertThat(response.items()).isEmpty();
        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(20);
        assertThat(response.totalElements()).isZero();
        assertThat(response.hasNext()).isFalse();
    }

    @Test
    void givenInvalidPagination_whenGetPrices_thenThrowsInvalidRequestWithoutRepositoryAccess() {
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, -1, 20))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("page");
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, 0, 0))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("size");
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, 0, 101))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("size");
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, 21_474_837, 100))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("page");

        verifyNoInteractions(priceRepository);
    }

    @Test
    void givenFromAfterTo_whenReadingPeriodData_thenThrowsInvalidRequestWithoutRepositoryAccess() {
        assertThatThrownBy(() -> priceService.getAverage(TO, FROM))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("from");
        assertThatThrownBy(() -> priceService.getPrices(TO, FROM, 0, 20))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("from");
        assertThatThrownBy(() -> priceService.getTrend(TO, FROM))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("from");

        verifyNoInteractions(priceRepository);
    }

    @Test
    void givenStoredPrice_whenGetLatest_thenReturnsLatestRecord() {
        Price price = new Price(SYMBOL, new BigDecimal("612.34500000"), Instant.parse("2026-09-30T12:00:00Z"));
        when(priceRepository.findFirstBySymbolOrderByFetchedAtDescIdDesc(SYMBOL)).thenReturn(Optional.of(price));

        PriceResponse response = priceService.getLatest();

        assertThat(response).isEqualTo(
                new PriceResponse(SYMBOL, "612.34500000", Instant.parse("2026-09-30T12:00:00Z")));
    }

    @Test
    void givenNoData_whenGetLatest_thenThrowsPriceNotFound() {
        when(priceRepository.findFirstBySymbolOrderByFetchedAtDescIdDesc(SYMBOL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> priceService.getLatest())
                .isInstanceOf(PriceNotFoundException.class)
                .hasMessageContaining(SYMBOL);
    }

    @Test
    void givenClockWithSubsecondPrecision_whenSavePrice_thenUsesClockAndTruncatesFetchedAtToSeconds() {
        BigDecimal priceValue = new BigDecimal("612.34500000");
        when(priceRepository.save(any(Price.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Price saved = priceService.savePrice(SYMBOL, priceValue);

        ArgumentCaptor<Price> captor = ArgumentCaptor.forClass(Price.class);
        verify(priceRepository).save(captor.capture());
        Price entity = captor.getValue();
        assertThat(entity.getSymbol()).isEqualTo(SYMBOL);
        assertThat(entity.getPrice()).isEqualTo(priceValue);
        assertThat(entity.getFetchedAt()).isEqualTo(FIXED_NOW_TRUNCATED);
        assertThat(saved).isSameAs(entity);
    }

    @Test
    void givenServiceMethods_whenInspectingTransactionalAnnotations_thenMatchReadOnlyAndIsolationRequirements() throws NoSuchMethodException {
        assertReadOnlyIsolation(PriceService.class.getMethod("getLatest"), Isolation.DEFAULT);
        assertReadOnlyIsolation(PriceService.class.getMethod("getAverage", Instant.class, Instant.class),
                Isolation.DEFAULT);
        assertReadOnlyIsolation(PriceService.class.getMethod("getPrices", Instant.class, Instant.class, int.class, int.class),
                Isolation.REPEATABLE_READ);
        assertReadOnlyIsolation(PriceService.class.getMethod("getTrend", Instant.class, Instant.class),
                Isolation.REPEATABLE_READ);

        Transactional save = PriceService.class
                .getMethod("savePrice", String.class, BigDecimal.class)
                .getAnnotation(Transactional.class);
        assertThat(save).isNotNull();
        assertThat(save.readOnly()).isFalse();
        assertThat(save.isolation()).isEqualTo(Isolation.DEFAULT);
    }

    private void stubTrend(Price earliest, Price latest) {
        when(priceRepository.findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(SYMBOL, FROM, TO))
                .thenReturn(Optional.of(earliest));
        when(priceRepository.findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtDescIdDesc(SYMBOL, FROM, TO))
                .thenReturn(Optional.of(latest));
    }

}
