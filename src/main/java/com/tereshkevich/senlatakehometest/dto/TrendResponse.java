package com.tereshkevich.senlatakehometest.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

@Schema(description = "Price trend over the requested period")
public record TrendResponse(
        @Schema(description = "Trading pair", example = "BNBUSDT") String symbol,
        @JsonProperty("start_date")
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        @Schema(description = "UTC date of the earliest record in the period", example = "2026-09-01")
        LocalDate startDate,
        @JsonProperty("end_date")
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
        @Schema(description = "UTC date of the latest record in the period", example = "2026-09-30")
        LocalDate endDate,
        @Schema(description = "UPWARD when the latest price is greater than the earliest, "
                + "DOWNWARD when lower, FLAT when equal") Trend trend
) {

    public enum Trend {
        UPWARD,
        DOWNWARD,
        FLAT
    }

}
