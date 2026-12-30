package com.tereshkevich.senlatakehometest.repository;

import com.tereshkevich.senlatakehometest.entity.Price;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

@Repository
public interface PriceRepository extends JpaRepository<Price, Long> {

    /**
     * Returns the latest price for the given symbol.
     */
    Optional<Price> findFirstBySymbolOrderByFetchedAtDescIdDesc(String symbol);

    /**
     * Returns a page of prices for the symbol within the inclusive {@code [from, to]} period.
     */
    Page<Price> findBySymbolAndFetchedAtBetween(String symbol, Instant from, Instant to, Pageable pageable);

    /**
     * Returns the count and sum of prices for the symbol within the inclusive {@code [from, to]} period.
     */
    @Query("""
            select new com.tereshkevich.senlatakehometest.repository.PriceRepository$PriceAggregate(count(p), sum(p.price))
            from Price p
            where p.symbol = :symbol and p.fetchedAt >= :from and p.fetchedAt <= :to
            """)
    PriceAggregate aggregatePrice(@Param("symbol") String symbol,
                                  @Param("from") Instant from,
                                  @Param("to") Instant to);

    /**
     * Returns the earliest price for the symbol within the inclusive {@code [from, to]} period.
     */
    Optional<Price> findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(
            String symbol, Instant from, Instant to);

    /**
     * Returns the latest price for the symbol within the inclusive {@code [from, to]} period.
     */
    Optional<Price> findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtDescIdDesc(
            String symbol, Instant from, Instant to);

    /**
     * Aggregated count and sum of prices for a period.
     */
    record PriceAggregate(long count, BigDecimal total) {
    }

}
