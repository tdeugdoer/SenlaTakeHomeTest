package com.tereshkevich.senlatakehometest.dto;

import com.tereshkevich.senlatakehometest.entity.Price;
import org.springframework.data.domain.Page;

import java.util.List;

public record PricePageResponse(
        List<PriceResponse> items,
        int page,
        int size,
        long totalElements,
        boolean hasNext
) {

    public static PricePageResponse from(Page<Price> page) {
        return new PricePageResponse(
                page.getContent().stream().map(PriceResponse::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.hasNext());
    }

}
