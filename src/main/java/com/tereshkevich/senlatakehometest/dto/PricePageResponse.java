package com.tereshkevich.senlatakehometest.dto;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Page of stored price records, newest first")
public record PricePageResponse(
        @Schema(description = "Records on this page") List<PriceResponse> items,
        @Schema(description = "Zero-based page index", example = "0") int page,
        @Schema(description = "Requested page size", example = "20") int size,
        @Schema(description = "Total number of matching records", example = "135") long totalElements,
        @Schema(description = "Whether another page exists") boolean hasNext
) {
}
