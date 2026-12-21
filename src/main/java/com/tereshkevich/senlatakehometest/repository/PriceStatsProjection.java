package com.tereshkevich.senlatakehometest.repository;

import java.math.BigDecimal;

public interface PriceStatsProjection {

    /**
     * Sum of prices in the period, or {@code null} when there are no rows.
     */
    BigDecimal getTotal();

    long getTotalCount();
}
