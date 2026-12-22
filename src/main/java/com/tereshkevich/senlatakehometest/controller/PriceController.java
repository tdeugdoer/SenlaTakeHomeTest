package com.tereshkevich.senlatakehometest.controller;

import java.time.Instant;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tereshkevich.senlatakehometest.dto.AveragePriceResponse;
import com.tereshkevich.senlatakehometest.dto.PricePageResponse;
import com.tereshkevich.senlatakehometest.dto.PriceResponse;
import com.tereshkevich.senlatakehometest.dto.TrendResponse;
import com.tereshkevich.senlatakehometest.service.PriceService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/v1/prices")
@Tag(name = "Prices", description = "Stored Binance average prices for the configured symbol")
@RequiredArgsConstructor
public class PriceController {

    private static final String PROBLEM_MEDIA_TYPE = "application/problem+json";

    private final PriceService priceService;

    @GetMapping("/latest")
    @Operation(summary = "Latest stored price",
            description = "Returns the most recently stored average price. 404 when no data has been stored yet.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Latest stored price"),
            @ApiResponse(responseCode = "404", description = "No price data has been stored yet",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "500", description = "Unexpected server error",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public PriceResponse getLatest() {
        return priceService.getLatest();
    }

    @GetMapping("/average")
    @Operation(summary = "Average price for a period",
            description = "Returns the arithmetic mean of stored prices with fetchedAt in [from, to]. "
                    + "404 when the period contains no data.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Average price for the period"),
            @ApiResponse(responseCode = "400", description = "Invalid request parameters",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "No price data in the requested period",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "500", description = "Unexpected server error",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public AveragePriceResponse getAverage(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @Parameter(description = "Period start (inclusive), ISO-8601 instant in UTC") Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @Parameter(description = "Period end (inclusive), ISO-8601 instant in UTC") Instant to) {
        return priceService.getAverage(from, to);
    }

    @GetMapping
    @Operation(summary = "Paginated prices for a period",
            description = "Returns stored prices with fetchedAt in [from, to], newest first. "
                    + "An empty page is returned when the period contains no data.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Requested page of prices"),
            @ApiResponse(responseCode = "400", description = "Invalid request parameters",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "500", description = "Unexpected server error",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public PricePageResponse getPrices(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @Parameter(description = "Period start (inclusive), ISO-8601 instant in UTC") Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @Parameter(description = "Period end (inclusive), ISO-8601 instant in UTC") Instant to,
            @RequestParam(defaultValue = "0")
            @Parameter(description = "Zero-based page index") int page,
            @RequestParam(defaultValue = "20")
            @Parameter(description = "Page size, 1..100") int size) {
        return priceService.getPrices(from, to, page, size);
    }

    @GetMapping("/trend")
    @Operation(summary = "Price trend for a period",
            description = "Compares the earliest and the latest stored price in [from, to] and returns "
                    + "UPWARD, DOWNWARD or FLAT with UTC dates of those records. "
                    + "404 when there are fewer than two records in the period.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Price trend for the period"),
            @ApiResponse(responseCode = "400", description = "Invalid request parameters",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "404", description = "Not enough data to calculate the trend",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class))),
            @ApiResponse(responseCode = "500", description = "Unexpected server error",
                    content = @Content(mediaType = PROBLEM_MEDIA_TYPE,
                            schema = @Schema(implementation = ProblemDetail.class)))
    })
    public TrendResponse getTrend(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @Parameter(description = "Period start (inclusive), ISO-8601 instant in UTC") Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            @Parameter(description = "Period end (inclusive), ISO-8601 instant in UTC") Instant to) {
        return priceService.getTrend(from, to);
    }
}
