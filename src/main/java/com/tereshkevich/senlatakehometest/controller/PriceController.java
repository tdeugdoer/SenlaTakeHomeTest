package com.tereshkevich.senlatakehometest.controller;

import com.tereshkevich.senlatakehometest.dto.AveragePriceResponse;
import com.tereshkevich.senlatakehometest.dto.PricePageResponse;
import com.tereshkevich.senlatakehometest.dto.PriceResponse;
import com.tereshkevich.senlatakehometest.dto.TrendResponse;
import com.tereshkevich.senlatakehometest.exception.InvalidRequestException;
import com.tereshkevich.senlatakehometest.exception.PriceNotFoundException;
import com.tereshkevich.senlatakehometest.service.PriceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/prices")
@RequiredArgsConstructor
public class PriceController {

    private final PriceService priceService;

    /**
     * Returns the latest stored price.
     *
     * <p>{@code GET /api/v1/prices/latest}.
     *
     * @return the latest price record
     * @throws PriceNotFoundException if no price has been stored
     */
    @GetMapping("/latest")
    public PriceResponse getLatest() {
        return priceService.getLatest();
    }

    /**
     * Returns the arithmetic mean of prices in the inclusive {@code [from, to]} period.
     *
     * <p>{@code GET /api/v1/prices/average}; the result has scale 8 and is rounded {@code HALF_UP}.
     *
     * @param from period start (inclusive), ISO-8601 instant in UTC
     * @param to   period end (inclusive), ISO-8601 instant in UTC
     * @return average price
     * @throws InvalidRequestException if {@code from} is after {@code to}
     * @throws PriceNotFoundException  if the period contains no records
     */
    @GetMapping("/average")
    public AveragePriceResponse getAverage(
            @RequestParam Instant from,
            @RequestParam Instant to) {
        return priceService.getAverage(from, to);
    }

    /**
     * Returns a page of prices in the inclusive {@code [from, to]} period ordered by
     * {@code fetchedAt} descending, then {@code id} descending.
     *
     * <p>{@code GET /api/v1/prices}. An empty period returns an empty page.
     *
     * @param from period start (inclusive), ISO-8601 instant in UTC
     * @param to   period end (inclusive), ISO-8601 instant in UTC
     * @param page zero-based page index, {@code >= 0}
     * @param size page size, {@code 1..100}
     * @return requested page of price records
     * @throws InvalidRequestException if the period or pagination parameters are invalid
     */
    @GetMapping
    public PricePageResponse getPrices(
            @RequestParam Instant from,
            @RequestParam Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return priceService.getPrices(from, to, page, size);
    }

    /**
     * Returns the price trend within the inclusive {@code [from, to]} period by comparing
     * the earliest and latest stored prices.
     *
     * <p>{@code GET /api/v1/prices/trend}. {@code start_date} and {@code end_date} are the
     * UTC dates of the earliest and latest records inside the period.
     *
     * @param from period start (inclusive), ISO-8601 instant in UTC
     * @param to   period end (inclusive), ISO-8601 instant in UTC
     * @return trend direction with the UTC dates of the compared records
     * @throws InvalidRequestException if {@code from} is after {@code to}
     * @throws PriceNotFoundException  if fewer than two records are found
     */
    @GetMapping("/trend")
    public TrendResponse getTrend(
            @RequestParam Instant from,
            @RequestParam Instant to) {
        return priceService.getTrend(from, to);
    }

}
