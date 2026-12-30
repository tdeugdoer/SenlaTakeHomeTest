package com.tereshkevich.senlatakehometest.client;

import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.exception.client.BinanceClientException;
import com.tereshkevich.senlatakehometest.util.BinanceRateLimitUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.retry.backoff.Sleeper;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Shared limiter for all Binance requests. Tracks the used weight reported by Binance,
 * uses the {@code Date} header to ignore stale responses and pauses all threads on 429/418.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BinanceRateLimiter {

    private static final String DEFAULT_WEIGHT_HEADER = "X-MBX-USED-WEIGHT-1M";

    private static final long RETRY_AFTER_BUFFER_MILLIS = 500;

    private final BinanceProperties properties;
    private final Clock clock;
    private final Sleeper sleeper;

    private final ReentrantLock lock = new ReentrantLock();

    private long weightLimit = -1;

    private long usedWeight;
    private Instant currentMinute;
    private Instant blockedUntil;

    /**
     * Updates the per-minute {@code REQUEST_WEIGHT} limit; non-positive values are ignored.
     */
    public void configureLimit(long limit) {
        if (limit <= 0) {
            log.warn("Ignoring invalid Binance weight limit: {}", limit);
            return;
        }
        lock.lock();
        try {
            weightLimit = limit;
            log.debug("Configured Binance weight limit {}", limit);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Blocks until the limiter allows the next Binance request.
     */
    public void acquire() {
        while (true) {
            Duration wait = nextWait();
            if (wait == null) {
                return;
            }
            sleep(wait);
        }
    }

    /**
     * Updates limiter state from a Binance response, including error responses.
     */
    public void onResponse(HttpHeaders headers, int statusCode) {
        lock.lock();
        try {
            Instant now = clock.instant();
            rollMinute(now);

            Instant serverDate = BinanceRateLimitUtils.parseServerDate(headers);
            Instant responseMinute = (serverDate != null ? serverDate : now).truncatedTo(ChronoUnit.MINUTES);
            boolean staleByMinute = currentMinute != null && responseMinute.isBefore(currentMinute);
            if (staleByMinute) {
                log.debug("Ignoring stale Binance response dated {} (current minute {})",
                        serverDate != null ? serverDate : now, currentMinute);
            }

            String usedWeightHeader = headers != null ? headers.getFirst(DEFAULT_WEIGHT_HEADER) : null;
            Long parsedUsedWeight = BinanceRateLimitUtils.parseNonNegativeLong(usedWeightHeader);
            if (parsedUsedWeight != null && !staleByMinute) {
                usedWeight = Math.max(usedWeight, parsedUsedWeight);
            }

            if (statusCode == 429 || statusCode == 418) {
                handleRateLimitResponse(headers, statusCode, now);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns how long to wait before the next request, or {@code null} if the request may proceed.
     * Caller must hold {@link #lock}.
     */
    private Duration nextWait() {
        lock.lock();
        try {
            Instant now = clock.instant();
            rollMinute(now);

            if (blockedUntil != null && blockedUntil.isAfter(now)) {
                return Duration.between(now, blockedUntil);
            }
            if (isWeightThresholdReached()) {
                return Duration.between(now, BinanceRateLimitUtils.nextMinuteStart(now));
            }
            return null;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Extends the global pause using {@code Retry-After}, falling back to the next minute.
     * Caller must hold {@link #lock}.
     */
    private void handleRateLimitResponse(HttpHeaders headers, int statusCode, Instant now) {
        String retryAfterHeader = headers != null ? headers.getFirst(HttpHeaders.RETRY_AFTER) : null;
        Duration retryAfter = BinanceRateLimitUtils.parseRetryAfter(retryAfterHeader);
        Duration pause = retryAfter != null
                ? retryAfter
                : Duration.between(now, BinanceRateLimitUtils.nextMinuteStart(now));

        Instant candidate;
        try {
            candidate = now.plus(pause).plusMillis(RETRY_AFTER_BUFFER_MILLIS);
        } catch (DateTimeException | ArithmeticException ex) {
            candidate = Instant.MAX;
        }

        if (blockedUntil == null || candidate.isAfter(blockedUntil)) {
            blockedUntil = candidate;
        }
        log.warn("Binance returned HTTP {}; pausing all requests until {} ({} ms)",
                statusCode, blockedUntil, BinanceRateLimitUtils.millisBetween(now, blockedUntil));
    }

    /**
     * Resets the used weight when the current minute advances. Caller must hold {@link #lock}.
     */
    private void rollMinute(Instant now) {
        Instant minute = now.truncatedTo(ChronoUnit.MINUTES);
        if (currentMinute == null || minute.isAfter(currentMinute)) {
            currentMinute = minute;
            usedWeight = 0;
        }
    }

    /**
     * Returns whether the used weight reached the configured safety threshold.
     * Caller must hold {@link #lock}.
     */
    private boolean isWeightThresholdReached() {
        long limit = weightLimit;
        if (limit <= 0) {
            return false;
        }
        int safetyPercent = properties.client().weightSafetyPercent();
        return usedWeight >= Math.ceilDiv(limit * safetyPercent, 100L);
    }

    /**
     * Sleeps for the given duration, restoring the interrupt flag and throwing on interruption.
     */
    private void sleep(Duration wait) {
        long millis = BinanceRateLimitUtils.toMillisAtLeastOne(wait);
        try {
            sleeper.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BinanceClientException("Interrupted while waiting for Binance rate limit", ex);
        }
    }

}
