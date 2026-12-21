package com.tereshkevich.senlatakehometest.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.tereshkevich.senlatakehometest.entity.Price;

public interface PriceRepository extends JpaRepository<Price, Long> {

    Optional<Price> findFirstBySymbolOrderByFetchedAtDescIdDesc(String symbol);

    Page<Price> findBySymbolAndFetchedAtBetween(String symbol, Instant from, Instant to, Pageable pageable);

    @Query("""
            select sum(p.price) as total, count(p) as totalCount
            from Price p
            where p.symbol = :symbol and p.fetchedAt >= :from and p.fetchedAt <= :to
            """)
    PriceStatsProjection aggregate(@Param("symbol") String symbol, @Param("from") Instant from, @Param("to") Instant to);

    Optional<Price> findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(
            String symbol, Instant from, Instant to);

    Optional<Price> findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtDescIdDesc(
            String symbol, Instant from, Instant to);
}
