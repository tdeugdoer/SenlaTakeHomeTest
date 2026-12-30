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
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PriceService {

    static final int AVERAGE_SCALE = 8;
    static final int MAX_PAGE_SIZE = 100;

    private final PriceRepository priceRepository;
    private final BinanceProperties properties;
    private final Clock clock;

    /**
     * Returns the latest stored price for the configured symbol.
     *
     * @return the latest price record
     * @throws PriceNotFoundException if no price has been stored
     */
    @Transactional(readOnly = true)
    public PriceResponse getLatest() {
        String symbol = properties.symbol();
        Price price = priceRepository.findFirstBySymbolOrderByFetchedAtDescIdDesc(symbol)
                .orElseThrow(() -> new PriceNotFoundException(
                        "No price data found for symbol " + symbol));
        return PriceResponse.from(price);
    }

    /**
     * Returns the arithmetic mean for the inclusive {@code [from, to]} period.
     * The result has scale 8 and is rounded {@code HALF_UP}.
     *
     * @param from period start (inclusive)
     * @param to   period end (inclusive)
     * @return average price
     * @throws InvalidRequestException if a boundary is {@code null} or {@code from} is after {@code to}
     * @throws PriceNotFoundException  if the period contains no records
     */
    @Transactional(readOnly = true)
    public AveragePriceResponse getAverage(Instant from, Instant to) {
        validatePeriod(from, to);
        String symbol = properties.symbol();

        PriceAggregate aggregate = priceRepository.aggregatePrice(symbol, from, to);
        if (aggregate == null || aggregate.count() == 0 || aggregate.total() == null) {
            throw new PriceNotFoundException(
                    "No price data found for symbol " + symbol + " in the requested period");
        }
        BigDecimal average = aggregate.total()
                .divide(BigDecimal.valueOf(aggregate.count()), AVERAGE_SCALE, RoundingMode.HALF_UP);
        return new AveragePriceResponse(average);
    }

    /**
     * Returns a page of prices in the inclusive {@code [from, to]} period ordered by
     * {@code fetchedAt} descending, then {@code id} descending. An empty period returns an empty page.
     *
     * @param from period start (inclusive)
     * @param to   period end (inclusive)
     * @param page zero-based page index, {@code >= 0}
     * @param size page size, between {@code 1} and {@value #MAX_PAGE_SIZE}
     * @return requested page of prices
     * @throws InvalidRequestException if the period or pagination parameters are invalid
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PricePageResponse getPrices(Instant from, Instant to, int page, int size) {
        validatePeriod(from, to);
        validatePagination(page, size);
        String symbol = properties.symbol();

        Pageable pageable = PageRequest.of(page, size,
                Sort.by(Sort.Order.desc("fetchedAt"), Sort.Order.desc("id")));
        Page<Price> result = priceRepository.findBySymbolAndFetchedAtBetween(symbol, from, to, pageable);
        return PricePageResponse.from(result);
    }

    /**
     * Returns the price trend for the inclusive {@code [from, to]} period by comparing
     * the earliest and latest prices. Dates are the UTC dates of those records.
     *
     * @param from period start (inclusive)
     * @param to   period end (inclusive)
     * @return trend direction with the UTC dates of the earliest and latest records
     * @throws InvalidRequestException if a boundary is {@code null} or {@code from} is after {@code to}
     * @throws PriceNotFoundException  if fewer than two records are found
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TrendResponse getTrend(Instant from, Instant to) {
        validatePeriod(from, to);
        String symbol = properties.symbol();

        Price earliest = priceRepository
                .findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(symbol, from, to)
                .orElseThrow(() -> new PriceNotFoundException(
                        "Not enough data to calculate trend for symbol " + symbol + " in the requested period"));
        Price latest = priceRepository
                .findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtDescIdDesc(symbol, from, to)
                .orElseThrow(() -> new PriceNotFoundException(
                        "Not enough data to calculate trend for symbol " + symbol + " in the requested period"));
        if (isSameRecord(earliest, latest)) {
            throw new PriceNotFoundException(
                    "Not enough data to calculate trend for symbol " + symbol + " in the requested period");
        }

        Trend trend = switch (latest.getPrice().compareTo(earliest.getPrice())) {
            case 1 -> Trend.UPWARD;
            case -1 -> Trend.DOWNWARD;
            default -> Trend.FLAT;
        };

        LocalDate startDate = earliest.getFetchedAt().atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate endDate = latest.getFetchedAt().atZone(ZoneOffset.UTC).toLocalDate();
        return new TrendResponse(symbol, startDate, endDate, trend);
    }

    /**
     * Saves a price with {@code fetchedAt} taken from the clock and truncated to seconds.
     *
     * @param symbol trading pair, must not be {@code null}
     * @param price  average price, must not be {@code null}
     * @return the persisted price
     * @throws NullPointerException if {@code symbol} or {@code price} is {@code null}
     */
    @Transactional
    public Price savePrice(String symbol, BigDecimal price) {
        Objects.requireNonNull(symbol, "symbol must not be null");
        Objects.requireNonNull(price, "price must not be null");
        Instant fetchedAt = Instant.now(clock).truncatedTo(ChronoUnit.SECONDS);
        Price entity = new Price(symbol, price, fetchedAt);
        return priceRepository.save(entity);
    }

    private static void validatePeriod(Instant from, Instant to) {
        if (from == null || to == null) {
            throw new InvalidRequestException("Parameters 'from' and 'to' are required");
        }
        if (from.isAfter(to)) {
            throw new InvalidRequestException("Parameter 'from' must not be after 'to'");
        }
    }

    private static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new InvalidRequestException("Parameter 'page' must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidRequestException(
                    "Parameter 'size' must be between 1 and " + MAX_PAGE_SIZE);
        }
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new InvalidRequestException(
                    "Parameter 'page' multiplied by 'size' must not exceed " + Integer.MAX_VALUE);
        }
    }

    private static boolean isSameRecord(Price first, Price second) {
        if (first == second) {
            return true;
        }
        return first.getId() != null && first.getId().equals(second.getId());
    }

}
