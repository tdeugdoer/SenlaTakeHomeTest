package com.tereshkevich.senlatakehometest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.dto.AveragePriceResponse;
import com.tereshkevich.senlatakehometest.dto.PricePageResponse;
import com.tereshkevich.senlatakehometest.dto.PriceResponse;
import com.tereshkevich.senlatakehometest.dto.TrendResponse;
import com.tereshkevich.senlatakehometest.dto.TrendResponse.Trend;
import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.exception.InsufficientDataException;
import com.tereshkevich.senlatakehometest.exception.InvalidRequestException;
import com.tereshkevich.senlatakehometest.exception.PriceNotFoundException;
import com.tereshkevich.senlatakehometest.mapper.PriceMapper;
import com.tereshkevich.senlatakehometest.repository.PriceRepository;

@ExtendWith(MockitoExtension.class)
class PriceServiceTest {

    private static final String SYMBOL = "BNBUSDT";
    private static final Instant FIXED_NOW = Instant.parse("2026-09-30T12:00:00Z");
    private static final Instant FROM = Instant.parse("2026-09-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-09-30T23:59:59Z");

    @Mock
    private PriceRepository priceRepository;

    private final PriceMapper priceMapper = Mappers.getMapper(PriceMapper.class);

    private PriceService priceService;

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
                        Duration.ofSeconds(10)));
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        priceService = new PriceService(priceRepository, properties, clock, priceMapper);
    }

    // ---------------------------------------------------------------- average

    @Test
    void getAverageDividesSumByCountWithScale8HalfUp() {
        stubAggregate("1220.24691357", 2L);

        AveragePriceResponse response = priceService.getAverage(FROM, TO);

        // 1220.24691357 / 2 = 610.123456785 -> HALF_UP to scale 8 -> 610.12345679
        assertThat(response.averagePrice().toPlainString()).isEqualTo("610.12345679");
        assertThat(response.averagePrice().scale()).isEqualTo(8);
        verify(priceRepository).countBySymbolAndFetchedAtBetween(SYMBOL, FROM, TO);
        verify(priceRepository).sumPrice(SYMBOL, FROM, TO);
    }

    @Test
    void getAverageRoundsHalfUpAndKeepsEightDecimals() {
        stubAggregate("100.00000000", 3L);

        AveragePriceResponse response = priceService.getAverage(FROM, TO);

        // 100 / 3 = 33.333333333... -> 33.33333333
        assertThat(response.averagePrice().toPlainString()).isEqualTo("33.33333333");
    }

    @Test
    void getAverageWithZeroCountThrowsPriceNotFound() {
        when(priceRepository.countBySymbolAndFetchedAtBetween(SYMBOL, FROM, TO)).thenReturn(0L);

        assertThatThrownBy(() -> priceService.getAverage(FROM, TO))
                .isInstanceOf(PriceNotFoundException.class)
                .hasMessageContaining(SYMBOL);
        verify(priceRepository, never()).sumPrice(any(), any(), any());
    }

    @Test
    void getAverageWithNullSumThrowsPriceNotFound() {
        when(priceRepository.countBySymbolAndFetchedAtBetween(SYMBOL, FROM, TO)).thenReturn(1L);
        when(priceRepository.sumPrice(SYMBOL, FROM, TO)).thenReturn(null);

        assertThatThrownBy(() -> priceService.getAverage(FROM, TO))
                .isInstanceOf(PriceNotFoundException.class);
    }

    @Test
    void getAverageWhenFromIsAfterToThrowsInvalidRequestWithoutRepositoryCall() {
        assertThatThrownBy(() -> priceService.getAverage(TO, FROM))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("from");

        verifyNoInteractions(priceRepository);
    }

    @Test
    void getAverageAcceptsEqualFromAndTo() {
        when(priceRepository.countBySymbolAndFetchedAtBetween(SYMBOL, FROM, FROM)).thenReturn(1L);
        when(priceRepository.sumPrice(SYMBOL, FROM, FROM)).thenReturn(new BigDecimal("100.00000000"));

        AveragePriceResponse response = priceService.getAverage(FROM, FROM);

        assertThat(response.averagePrice().toPlainString()).isEqualTo("100.00000000");
        verify(priceRepository).countBySymbolAndFetchedAtBetween(SYMBOL, FROM, FROM);
        verify(priceRepository).sumPrice(SYMBOL, FROM, FROM);
    }

    // -------------------------------------------------------------- pagination

    @Test
    void getPricesReturnsPageWithDescendingSortAndHasNextTrue() {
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
        assertThat(response.items()).hasSize(2);
        assertThat(response.items().get(0))
                .isEqualTo(new PriceResponse(SYMBOL, new BigDecimal("120.00000000"),
                        Instant.parse("2026-09-30T10:00:00Z")));
        assertThat(response.items().get(1).price()).isEqualByComparingTo("110.00000000");

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(priceRepository).findBySymbolAndFetchedAtBetween(eq(SYMBOL), eq(FROM), eq(TO), captor.capture());
        Pageable pageable = captor.getValue();
        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(2);
        assertThat(pageable.getSort().stream().map(Sort.Order::getProperty).toList())
                .containsExactly("fetchedAt", "id");
        assertThat(pageable.getSort().getOrderFor("fetchedAt").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(pageable.getSort().getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void getPricesMarksHasNextFalseOnLastPage() {
        Price last = new Price(SYMBOL, new BigDecimal("100.00000000"), Instant.parse("2026-09-01T00:00:00Z"));

        when(priceRepository.findBySymbolAndFetchedAtBetween(eq(SYMBOL), eq(FROM), eq(TO), any(Pageable.class)))
                .thenAnswer(invocation -> {
                    Pageable pageable = invocation.getArgument(3);
                    return new PageImpl<>(List.of(last), pageable, 5);
                });

        PricePageResponse response = priceService.getPrices(FROM, TO, 2, 2);

        assertThat(response.page()).isEqualTo(2);
        assertThat(response.size()).isEqualTo(2);
        assertThat(response.totalElements()).isEqualTo(5);
        assertThat(response.hasNext()).isFalse();
        assertThat(response.items()).hasSize(1);

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(priceRepository).findBySymbolAndFetchedAtBetween(eq(SYMBOL), eq(FROM), eq(TO), captor.capture());
        assertThat(captor.getValue().getPageNumber()).isEqualTo(2);
        assertThat(captor.getValue().getPageSize()).isEqualTo(2);
    }

    @Test
    void getPricesAcceptsMaxPageSize() {
        when(priceRepository.findBySymbolAndFetchedAtBetween(eq(SYMBOL), eq(FROM), eq(TO), any(Pageable.class)))
                .thenAnswer(invocation -> Page.empty(invocation.getArgument(3)));

        PricePageResponse response = priceService.getPrices(FROM, TO, 0, 100);

        assertThat(response.size()).isEqualTo(100);
        assertThat(response.items()).isEmpty();
        assertThat(response.totalElements()).isZero();
        assertThat(response.hasNext()).isFalse();
    }

    @Test
    void getPricesWithNegativePageThrowsInvalidRequest() {
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, -1, 20))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("page");

        verifyNoInteractions(priceRepository);
    }

    @Test
    void getPricesWithZeroSizeThrowsInvalidRequest() {
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, 0, 0))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("size");

        verifyNoInteractions(priceRepository);
    }

    @Test
    void getPricesWithSizeAboveLimitThrowsInvalidRequest() {
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, 0, 101))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("size");

        verifyNoInteractions(priceRepository);
    }

    @Test
    void getPricesWithHugePageAndSizeThrowsInvalidRequest() {
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, 1_000_000_000, 3))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("page");
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, Integer.MAX_VALUE, 2))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("page");
        // 21_474_837 * 100 = 2_147_483_700 > Integer.MAX_VALUE
        assertThatThrownBy(() -> priceService.getPrices(FROM, TO, 21_474_837, 100))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("page");

        verifyNoInteractions(priceRepository);
    }

    @Test
    void getPricesAcceptsPageSizeProductAtIntMaxBoundary() {
        when(priceRepository.findBySymbolAndFetchedAtBetween(eq(SYMBOL), eq(FROM), eq(TO), any(Pageable.class)))
                .thenAnswer(invocation -> Page.empty(invocation.getArgument(3)));

        // 21_474_836 * 100 = 2_147_483_600 <= Integer.MAX_VALUE
        PricePageResponse response = priceService.getPrices(FROM, TO, 21_474_836, 100);

        assertThat(response.size()).isEqualTo(100);
        assertThat(response.items()).isEmpty();
        assertThat(response.totalElements()).isZero();
    }

    @Test
    void getPricesWhenFromIsAfterToThrowsInvalidRequest() {
        assertThatThrownBy(() -> priceService.getPrices(TO, FROM, 0, 20))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("from");

        verifyNoInteractions(priceRepository);
    }

    // ------------------------------------------------------------------- trend

    @Test
    void getTrendReturnsUpwardWithUtcDates() {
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
    void getTrendReturnsDownward() {
        Price earliest = new Price(SYMBOL, new BigDecimal("200.00000000"), Instant.parse("2026-09-01T00:00:00Z"));
        Price latest = new Price(SYMBOL, new BigDecimal("199.99999999"), Instant.parse("2026-09-30T23:59:59Z"));
        stubTrend(earliest, latest);

        TrendResponse response = priceService.getTrend(FROM, TO);

        assertThat(response.trend()).isEqualTo(Trend.DOWNWARD);
        assertThat(response.startDate()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(response.endDate()).isEqualTo(LocalDate.of(2026, 9, 30));
    }

    @Test
    void getTrendReturnsFlatWhenPricesAreEqualIgnoringScale() {
        Price earliest = new Price(SYMBOL, new BigDecimal("100.0"), Instant.parse("2026-09-01T00:00:00Z"));
        Price latest = new Price(SYMBOL, new BigDecimal("100.00000000"), Instant.parse("2026-09-30T00:00:00Z"));
        stubTrend(earliest, latest);

        TrendResponse response = priceService.getTrend(FROM, TO);

        assertThat(response.trend()).isEqualTo(Trend.FLAT);
    }

    @Test
    void getTrendWithSingleRecordThrowsInsufficientData() {
        Price only = new Price(SYMBOL, new BigDecimal("100.00000000"), Instant.parse("2026-09-10T00:00:00Z"));
        stubTrend(only, only);

        assertThatThrownBy(() -> priceService.getTrend(FROM, TO))
                .isInstanceOf(InsufficientDataException.class)
                .hasMessageContaining(SYMBOL);
    }

    @Test
    void getTrendWithoutDataThrowsInsufficientData() {
        when(priceRepository.findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(SYMBOL, FROM, TO))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> priceService.getTrend(FROM, TO))
                .isInstanceOf(InsufficientDataException.class);
    }

    @Test
    void getTrendWhenLatestLookupIsEmptyThrowsInsufficientData() {
        Price earliest = new Price(SYMBOL, new BigDecimal("100.00000000"), Instant.parse("2026-09-01T00:00:00Z"));
        when(priceRepository.findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(SYMBOL, FROM, TO))
                .thenReturn(Optional.of(earliest));
        when(priceRepository.findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtDescIdDesc(SYMBOL, FROM, TO))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> priceService.getTrend(FROM, TO))
                .isInstanceOf(InsufficientDataException.class);
    }

    @Test
    void getTrendWhenFromIsAfterToThrowsInvalidRequest() {
        assertThatThrownBy(() -> priceService.getTrend(TO, FROM))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("from");

        verifyNoInteractions(priceRepository);
    }

    // ------------------------------------------------------------------ latest

    @Test
    void getLatestReturnsLatestRecord() {
        Price price = new Price(SYMBOL, new BigDecimal("612.34500000"), Instant.parse("2026-09-30T12:00:00Z"));
        when(priceRepository.findFirstBySymbolOrderByFetchedAtDescIdDesc(SYMBOL)).thenReturn(Optional.of(price));

        PriceResponse response = priceService.getLatest();

        assertThat(response).isEqualTo(new PriceResponse(SYMBOL, new BigDecimal("612.34500000"),
                Instant.parse("2026-09-30T12:00:00Z")));
    }

    @Test
    void getLatestWhenNoDataThrowsPriceNotFound() {
        when(priceRepository.findFirstBySymbolOrderByFetchedAtDescIdDesc(SYMBOL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> priceService.getLatest())
                .isInstanceOf(PriceNotFoundException.class)
                .hasMessageContaining(SYMBOL);
    }

    // --------------------------------------------------------------- savePrice

    @Test
    void savePriceUsesClockForFetchedAtAndPreservesSymbolAndPrice() {
        BigDecimal priceValue = new BigDecimal("612.34500000");
        when(priceRepository.save(any(Price.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Price saved = priceService.savePrice(SYMBOL, priceValue);

        ArgumentCaptor<Price> captor = ArgumentCaptor.forClass(Price.class);
        verify(priceRepository).save(captor.capture());
        Price entity = captor.getValue();
        assertThat(entity.getSymbol()).isEqualTo(SYMBOL);
        assertThat(entity.getPrice()).isEqualByComparingTo(priceValue);
        assertThat(entity.getPrice()).isEqualTo(priceValue);
        assertThat(entity.getFetchedAt()).isEqualTo(FIXED_NOW);
        assertThat(saved).isSameAs(entity);
    }

    @Test
    void savePriceRejectsNullArguments() {
        assertThatThrownBy(() -> priceService.savePrice(null, BigDecimal.ONE))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> priceService.savePrice(SYMBOL, null))
                .isInstanceOf(NullPointerException.class);

        verifyNoInteractions(priceRepository);
    }

    // ---------------------------------------------------------- transactions

    @Test
    void readMethodsAreTransactionalReadOnlyWithRepeatableReadIsolation() throws NoSuchMethodException {
        List<Method> readMethods = List.of(
                PriceService.class.getMethod("getLatest"),
                PriceService.class.getMethod("getAverage", Instant.class, Instant.class),
                PriceService.class.getMethod("getPrices", Instant.class, Instant.class, int.class, int.class),
                PriceService.class.getMethod("getTrend", Instant.class, Instant.class));

        for (Method method : readMethods) {
            Transactional transactional = method.getAnnotation(Transactional.class);
            assertThat(transactional).as("@Transactional on %s", method.getName()).isNotNull();
            assertThat(transactional.readOnly()).as("readOnly on %s", method.getName()).isTrue();
            assertThat(transactional.isolation())
                    .as("isolation on %s", method.getName())
                    .isEqualTo(Isolation.REPEATABLE_READ);
        }
    }

    @Test
    void savePriceIsTransactionalReadWriteWithDefaultIsolation() throws NoSuchMethodException {
        Transactional transactional = PriceService.class
                .getMethod("savePrice", String.class, BigDecimal.class)
                .getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.readOnly()).isFalse();
        assertThat(transactional.isolation()).isEqualTo(Isolation.DEFAULT);
    }

    private void stubAggregate(String total, long count) {
        when(priceRepository.countBySymbolAndFetchedAtBetween(SYMBOL, FROM, TO)).thenReturn(count);
        when(priceRepository.sumPrice(SYMBOL, FROM, TO)).thenReturn(new BigDecimal(total));
    }

    private void stubTrend(Price earliest, Price latest) {
        when(priceRepository.findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(SYMBOL, FROM, TO))
                .thenReturn(Optional.of(earliest));
        when(priceRepository.findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtDescIdDesc(SYMBOL, FROM, TO))
                .thenReturn(Optional.of(latest));
    }
}
