package com.tereshkevich.senlatakehometest.client;

import java.time.Duration;

import org.springframework.retry.RetryContext;
import org.springframework.retry.backoff.BackOffContext;
import org.springframework.retry.backoff.BackOffInterruptedException;
import org.springframework.retry.backoff.BackOffPolicy;
import org.springframework.retry.backoff.Sleeper;

import com.tereshkevich.senlatakehometest.config.BinanceProperties;

import lombok.extern.slf4j.Slf4j;

/**
 * Backoff policy for Binance requests: exponential backoff with an optional cap,
 * or the {@code Retry-After} delay from a {@code 429} response when present.
 */
@Slf4j
public class BinanceBackOffPolicy implements BackOffPolicy {

    private static final int MAX_BACKOFF_SHIFT = 30;
    private static final Duration MAX_DURATION = Duration.ofSeconds(Long.MAX_VALUE);

    private final BinanceProperties.Client clientProperties;
    private final Sleeper sleeper;

    public BinanceBackOffPolicy(BinanceProperties.Client clientProperties, Sleeper sleeper) {
        this.clientProperties = clientProperties;
        this.sleeper = sleeper;
    }

    @Override
    public BackOffContext start(RetryContext retryContext) {
        return new BinanceBackOffContext(retryContext);
    }

    @Override
    public void backOff(BackOffContext backOffContext) throws BackOffInterruptedException {
        if (!(backOffContext instanceof BinanceBackOffContext context)) {
            return;
        }
        Throwable lastThrowable = context.retryContext().getLastThrowable();
        int attemptIndex = context.nextAttemptIndex();
        Duration delay = resolveDelay(lastThrowable, attemptIndex);
        log.warn("Binance avgPrice request failed on retry attempt {}/{}: {}. Retrying after {}",
                attemptIndex + 1, Math.max(1, clientProperties.maxAttempts()),
                lastThrowable != null ? lastThrowable.getMessage() : "unknown error", delay);
        try {
            sleeper.sleep(toMillisSaturated(delay));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BackOffInterruptedException(
                    "Interrupted while waiting before retrying Binance request", ex);
        }
    }

    private Duration resolveDelay(Throwable lastThrowable, int attemptIndex) {
        if (lastThrowable instanceof BinanceClientException ex && ex.getRetryAfter() != null) {
            return capNonNegative(ex.getRetryAfter(), clientProperties.maxRetryAfter());
        }
        Duration base = normalizeNonNegative(clientProperties.retryBackoff());
        if (base.isZero()) {
            return Duration.ZERO;
        }
        // Семантика maxRetryBackoff: null или отрицательное значение — "без ограничения";
        // ноль и положительное значение — верхняя граница задержки (PT0S означает нулевую задержку).
        Duration maxRetryBackoff = clientProperties.maxRetryBackoff();
        Duration cap = maxRetryBackoff != null && !maxRetryBackoff.isNegative() ? maxRetryBackoff : null;
        if (cap != null && cap.isZero()) {
            return Duration.ZERO;
        }
        int shift = Math.min(Math.max(attemptIndex, 0), MAX_BACKOFF_SHIFT);
        long factor = 1L << shift;
        if (cap != null) {
            // Проверка до умножения исключает переполнение и сразу возвращает cap, если задержка его превысит.
            if (base.compareTo(cap.dividedBy(factor)) > 0) {
                return cap;
            }
            return base.multipliedBy(factor);
        }
        try {
            return base.multipliedBy(factor);
        } catch (ArithmeticException ex) {
            // Без cap и при переполнении Duration возвращаем максимально представимое значение.
            return MAX_DURATION;
        }
    }

    private static Duration capNonNegative(Duration delay, Duration maxDelay) {
        Duration normalized = normalizeNonNegative(delay);
        if (maxDelay != null && !maxDelay.isNegative() && normalized.compareTo(maxDelay) > 0) {
            return maxDelay;
        }
        return normalized;
    }

    private static Duration normalizeNonNegative(Duration duration) {
        return duration == null || duration.isNegative() ? Duration.ZERO : duration;
    }

    private static long toMillisSaturated(Duration delay) {
        try {
            return delay.toMillis();
        } catch (ArithmeticException ex) {
            return Long.MAX_VALUE;
        }
    }

    private static final class BinanceBackOffContext implements BackOffContext {

        private final RetryContext retryContext;
        private int attemptIndex;

        private BinanceBackOffContext(RetryContext retryContext) {
            this.retryContext = retryContext;
        }

        private RetryContext retryContext() {
            return retryContext;
        }

        private int nextAttemptIndex() {
            return attemptIndex++;
        }
    }
}
