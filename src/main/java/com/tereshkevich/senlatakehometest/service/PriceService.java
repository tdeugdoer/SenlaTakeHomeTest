package com.tereshkevich.senlatakehometest.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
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
import com.tereshkevich.senlatakehometest.repository.PriceRepository;
import com.tereshkevich.senlatakehometest.repository.PriceStatsProjection;

@Service
public class PriceService {

    static final int AVERAGE_SCALE = 8;
    static final int MAX_PAGE_SIZE = 100;

    private final PriceRepository priceRepository;
    private final BinanceProperties properties;
    private final Clock clock;

    public PriceService(PriceRepository priceRepository, BinanceProperties properties, Clock clock) {
        this.priceRepository = priceRepository;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PriceResponse getLatest() {
        String symbol = properties.symbol();
        Price price = priceRepository.findFirstBySymbolOrderByFetchedAtDescIdDesc(symbol)
                .orElseThrow(() -> new PriceNotFoundException(
                        "No price data found for symbol " + symbol));
        return toPriceResponse(price);
    }

    @Transactional(readOnly = true)
    public AveragePriceResponse getAverage(Instant from, Instant to) {
        validatePeriod(from, to);
        String symbol = properties.symbol();

        PriceStatsProjection stats = priceRepository.aggregate(symbol, from, to);
        if (stats == null || stats.getTotalCount() == 0 || stats.getTotal() == null) {
            throw new PriceNotFoundException(
                    "No price data found for symbol " + symbol + " in the requested period");
        }
        BigDecimal average = stats.getTotal()
                .divide(BigDecimal.valueOf(stats.getTotalCount()), AVERAGE_SCALE, RoundingMode.HALF_UP);
        return new AveragePriceResponse(average);
    }

    @Transactional(readOnly = true)
    public PricePageResponse getPrices(Instant from, Instant to, int page, int size) {
        validatePeriod(from, to);
        validatePagination(page, size);
        String symbol = properties.symbol();

        Pageable pageable = PageRequest.of(page, size,
                Sort.by(Sort.Order.desc("fetchedAt"), Sort.Order.desc("id")));
        Page<Price> result = priceRepository.findBySymbolAndFetchedAtBetween(symbol, from, to, pageable);
        List<PriceResponse> items = result.getContent().stream()
                .map(PriceService::toPriceResponse)
                .toList();
        return new PricePageResponse(items, page, size, result.getTotalElements(), result.hasNext());
    }

    @Transactional(readOnly = true)
    public TrendResponse getTrend(Instant from, Instant to) {
        validatePeriod(from, to);
        String symbol = properties.symbol();

        Price earliest = priceRepository
                .findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(symbol, from, to)
                .orElseThrow(() -> new InsufficientDataException(
                        "Not enough data to calculate trend for symbol " + symbol + " in the requested period"));
        Price latest = priceRepository
                .findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtDescIdDesc(symbol, from, to)
                .orElseThrow(() -> new InsufficientDataException(
                        "Not enough data to calculate trend for symbol " + symbol + " in the requested period"));
        if (isSameRecord(earliest, latest)) {
            throw new InsufficientDataException(
                    "Not enough data to calculate trend for symbol " + symbol + " in the requested period");
        }

        int comparison = latest.getPrice().compareTo(earliest.getPrice());
        Trend trend;
        if (comparison > 0) {
            trend = Trend.UPWARD;
        } else if (comparison < 0) {
            trend = Trend.DOWNWARD;
        } else {
            trend = Trend.FLAT;
        }

        LocalDate startDate = earliest.getFetchedAt().atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate endDate = latest.getFetchedAt().atZone(ZoneOffset.UTC).toLocalDate();
        return new TrendResponse(symbol, startDate, endDate, trend);
    }

    @Transactional
    public Price savePrice(String symbol, BigDecimal price) {
        Objects.requireNonNull(symbol, "symbol must not be null");
        Objects.requireNonNull(price, "price must not be null");
        Price entity = new Price(symbol, price, Instant.now(clock));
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

    private static PriceResponse toPriceResponse(Price price) {
        return new PriceResponse(price.getSymbol(), price.getPrice(), price.getFetchedAt());
    }
}
