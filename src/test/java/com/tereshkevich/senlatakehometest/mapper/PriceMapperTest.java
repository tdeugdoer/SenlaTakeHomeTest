package com.tereshkevich.senlatakehometest.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import com.tereshkevich.senlatakehometest.dto.AveragePriceResponse;
import com.tereshkevich.senlatakehometest.dto.PricePageResponse;
import com.tereshkevich.senlatakehometest.dto.PriceResponse;
import com.tereshkevich.senlatakehometest.entity.Price;

class PriceMapperTest {

    private static final String SYMBOL = "BNBUSDT";
    private static final Instant FETCHED_AT = Instant.parse("2026-09-30T12:00:00Z");

    private final PriceMapper priceMapper = Mappers.getMapper(PriceMapper.class);

    @Test
    void toPriceResponseCopiesAllFields() {
        Price price = new Price(SYMBOL, new BigDecimal("612.34500000"), FETCHED_AT);

        PriceResponse response = priceMapper.toPriceResponse(price);

        assertThat(response).isEqualTo(new PriceResponse(SYMBOL, new BigDecimal("612.34500000"), FETCHED_AT));
    }

    @Test
    void toPageResponseMapsContentAndPaginationMetadata() {
        Price first = new Price(SYMBOL, new BigDecimal("120.00000000"), Instant.parse("2026-09-30T10:00:00Z"));
        Price second = new Price(SYMBOL, new BigDecimal("110.00000000"), Instant.parse("2026-09-20T10:00:00Z"));
        PricePageResponse response = priceMapper.toPageResponse(List.of(first, second), 1, 2, 5, true);

        assertThat(response.items()).containsExactly(
                new PriceResponse(SYMBOL, new BigDecimal("120.00000000"), Instant.parse("2026-09-30T10:00:00Z")),
                new PriceResponse(SYMBOL, new BigDecimal("110.00000000"), Instant.parse("2026-09-20T10:00:00Z")));
        assertThat(response.page()).isEqualTo(1);
        assertThat(response.size()).isEqualTo(2);
        assertThat(response.totalElements()).isEqualTo(5);
        assertThat(response.hasNext()).isTrue();
    }

    @Test
    void toPageResponseMapsEmptyPageToEmptyItemsListNotNull() {
        PricePageResponse response = priceMapper.toPageResponse(List.of(), 0, 20, 0, false);

        assertThat(response.items()).isNotNull().isEmpty();
        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(20);
        assertThat(response.totalElements()).isZero();
        assertThat(response.hasNext()).isFalse();
    }

    @Test
    void toAveragePriceResponseWrapsValue() {
        AveragePriceResponse response = priceMapper.toAveragePriceResponse(new BigDecimal("610.12345679"));

        assertThat(response.averagePrice()).isEqualByComparingTo("610.12345679");
    }
}
