package com.tereshkevich.senlatakehometest.controller;

import java.time.Instant;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tereshkevich.senlatakehometest.dto.AveragePriceResponse;
import com.tereshkevich.senlatakehometest.dto.PricePageResponse;
import com.tereshkevich.senlatakehometest.dto.PriceResponse;
import com.tereshkevich.senlatakehometest.dto.TrendResponse;
import com.tereshkevich.senlatakehometest.exception.InsufficientDataException;
import com.tereshkevich.senlatakehometest.exception.InvalidRequestException;
import com.tereshkevich.senlatakehometest.exception.PriceNotFoundException;
import com.tereshkevich.senlatakehometest.service.PriceService;

import lombok.RequiredArgsConstructor;

/**
 * REST API over the average Binance prices stored in the database.
 *
 * <p>All timestamps are ISO-8601 instants in UTC. Periods use an inclusive
 * {@code [from, to]} range. The endpoint base path is {@code /api/v1/prices}.
 * Request validation errors are mapped to {@code 400 Bad Request} and missing
 * data errors to {@code 404 Not Found} in the {@code ProblemDetail} format.
 */
@RestController
@RequestMapping("/api/v1/prices")
@RequiredArgsConstructor
public class PriceController {

    private final PriceService priceService;

    /**
     * Returns the most recently stored average price.
     *
     * <p>{@code GET /api/v1/prices/latest}.
     *
     * @return the latest stored price record for the configured symbol
     * @throws PriceNotFoundException if no price has been stored for the configured symbol
     */
    @GetMapping("/latest")
    public PriceResponse getLatest() {
        return priceService.getLatest();
    }

    /**
     * Returns the arithmetic mean of stored prices whose {@code fetchedAt}
     * falls within the inclusive period {@code [from, to]}.
     *
     * <p>{@code GET /api/v1/prices/average}.
     *
     * @param from period start (inclusive), ISO-8601 instant in UTC
     * @param to   period end (inclusive), ISO-8601 instant in UTC
     * @return average price with scale 8, rounded HALF_UP
     * @throws InvalidRequestException if {@code from} is after {@code to}; missing or malformed
     *                                 {@code from}/{@code to} are rejected with 400 by Spring MVC
     *                                 before this method is invoked
     * @throws PriceNotFoundException  if the period contains no records for the configured symbol
     */
    @GetMapping("/average")
    public AveragePriceResponse getAverage(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return priceService.getAverage(from, to);
    }

    /**
     * Returns a page of stored prices whose {@code fetchedAt} falls within the
     * inclusive period {@code [from, to]}, ordered by {@code fetchedAt} descending
     * and then by {@code id} descending.
     *
     * <p>{@code GET /api/v1/prices}. An empty page ({@code items: []},
     * {@code totalElements: 0}) is returned when the period contains no data.
     *
     * @param from period start (inclusive), ISO-8601 instant in UTC
     * @param to   period end (inclusive), ISO-8601 instant in UTC
     * @param page zero-based page index, must be {@code >= 0}
     * @param size page size, must be between {@code 1} and {@code 100}
     * @return requested page of price records
     * @throws InvalidRequestException if {@code from} is after {@code to}, {@code page} or
     *                                 {@code size} is out of range, or {@code page * size}
     *                                 overflows; missing or malformed {@code from}/{@code to} are
     *                                 rejected with 400 by Spring MVC before this method is invoked
     */
    @GetMapping
    public PricePageResponse getPrices(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return priceService.getPrices(from, to, page, size);
    }

    /**
     * Returns the price trend within the inclusive period {@code [from, to]} by
     * comparing the earliest and the latest stored prices.
     *
     * <p>{@code GET /api/v1/prices/trend}. {@code start_date} and {@code end_date}
     * are the UTC dates of the earliest and the latest records inside the period.
     *
     * @param from period start (inclusive), ISO-8601 instant in UTC
     * @param to   period end (inclusive), ISO-8601 instant in UTC
     * @return trend direction ({@code UPWARD}, {@code DOWNWARD} or {@code FLAT})
     *         with the UTC dates of the compared records
     * @throws InvalidRequestException   if {@code from} is after {@code to}; missing or malformed
     *                                   {@code from}/{@code to} are rejected with 400 by Spring MVC
     *                                   before this method is invoked
     * @throws InsufficientDataException if the period contains fewer than two records for the
     *                                   configured symbol
     */
    @GetMapping("/trend")
    public TrendResponse getTrend(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return priceService.getTrend(from, to);
    }
}
