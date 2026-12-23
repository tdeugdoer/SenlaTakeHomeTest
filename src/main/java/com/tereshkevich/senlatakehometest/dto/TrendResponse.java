package com.tereshkevich.senlatakehometest.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Price trend over the requested period.
 *
 * @param symbol    trading pair
 * @param startDate UTC date of the earliest record in the period
 * @param endDate   UTC date of the latest record in the period
 * @param trend     UPWARD when the latest price is greater than the earliest,
 *                  DOWNWARD when lower, FLAT when equal
 */
public record TrendResponse(
        String symbol,
        @JsonProperty("start_date")
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        LocalDate startDate,
        @JsonProperty("end_date")
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        LocalDate endDate,
        Trend trend
) {

    public enum Trend {
        UPWARD,
        DOWNWARD,
        FLAT
    }

}
