package com.tereshkevich.senlatakehometest.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.tereshkevich.senlatakehometest.entity.Price;

@Repository
public interface PriceRepository extends JpaRepository<Price, Long> {

    Optional<Price> findFirstBySymbolOrderByFetchedAtDescIdDesc(String symbol);

    Page<Price> findBySymbolAndFetchedAtBetween(String symbol, Instant from, Instant to, Pageable pageable);

    long countBySymbolAndFetchedAtBetween(String symbol, Instant from, Instant to);

    @Query("""
            select sum(p.price)
            from Price p
            where p.symbol = :symbol and p.fetchedAt >= :from and p.fetchedAt <= :to
            """)
    BigDecimal sumPrice(@Param("symbol") String symbol, @Param("from") Instant from, @Param("to") Instant to);

    Optional<Price> findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtAscIdAsc(
            String symbol, Instant from, Instant to);

    Optional<Price> findFirstBySymbolAndFetchedAtBetweenOrderByFetchedAtDescIdDesc(
            String symbol, Instant from, Instant to);
}
