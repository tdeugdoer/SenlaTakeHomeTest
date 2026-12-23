package com.tereshkevich.senlatakehometest.dto;

import java.util.List;

/**
 * Page of stored price records, newest first.
 *
 * @param items         records on this page
 * @param page          zero-based page index
 * @param size          requested page size
 * @param totalElements total number of matching records
 * @param hasNext       whether another page exists
 */
public record PricePageResponse(
        List<PriceResponse> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {
}
