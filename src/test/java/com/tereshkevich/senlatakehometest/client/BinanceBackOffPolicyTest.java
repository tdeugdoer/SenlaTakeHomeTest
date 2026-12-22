package com.tereshkevich.senlatakehometest.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.retry.RetryContext;
import org.springframework.retry.backoff.BackOffContext;
import org.springframework.retry.backoff.BackOffInterruptedException;
import org.springframework.retry.backoff.Sleeper;
import org.springframework.retry.context.RetryContextSupport;

import com.tereshkevich.senlatakehometest.config.BinanceProperties;

class BinanceBackOffPolicyTest {

    private static final Duration DEFAULT_BACKOFF = Duration.ofMillis(500);
    private static final Duration DEFAULT_MAX_BACKOFF = Duration.ofSeconds(10);
    private static final Duration DEFAULT_MAX_RETRY_AFTER = Duration.ofSeconds(10);

    // ------------------------------------------------------------ Retry-After

    @Test
    void honoursRetryAfterFromRetryableException() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, DEFAULT_MAX_BACKOFF, DEFAULT_MAX_RETRY_AFTER);
        BinanceClientException ex = BinanceClientException.retryable(
                "429", 429, Duration.ofSeconds(2), null);

        runBackOff(client, ex, 1, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(2_000L);
    }

    @Test
    void capsRetryAfterByMaxRetryAfter() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, DEFAULT_MAX_BACKOFF, Duration.ofSeconds(5));
        BinanceClientException ex = BinanceClientException.retryable(
                "429", 429, Duration.ofSeconds(30), null);

        runBackOff(client, ex, 1, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(5_000L);
    }

    @Test
    void ignoresNegativeMaxRetryAfterWhenCappingRetryAfter() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, DEFAULT_MAX_BACKOFF, Duration.ofSeconds(-1));
        BinanceClientException ex = BinanceClientException.retryable(
                "429", 429, Duration.ofSeconds(30), null);

        runBackOff(client, ex, 1, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(30_000L);
    }

    @Test
    void zeroMaxRetryAfterCapsRetryAfterToZero() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, DEFAULT_MAX_BACKOFF, Duration.ZERO);
        BinanceClientException ex = BinanceClientException.retryable(
                "429", 429, Duration.ofSeconds(30), null);

        runBackOff(client, ex, 1, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(0L);
    }

    @Test
    void normalizesNegativeRetryAfterToZero() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, DEFAULT_MAX_BACKOFF, DEFAULT_MAX_RETRY_AFTER);
        BinanceClientException ex = BinanceClientException.retryable(
                "429", 429, Duration.ofSeconds(-5), null);

        runBackOff(client, ex, 1, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(0L);
    }

    @Test
    void fallsBackToExponentialBackoffWhenRetryAfterIsMissing() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, DEFAULT_MAX_BACKOFF, DEFAULT_MAX_RETRY_AFTER);
        BinanceClientException ex = BinanceClientException.retryable("503", 503, null, null);

        runBackOff(client, ex, 3, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(500L, 1_000L, 2_000L);
    }

    // ------------------------------------------------------------ exponential

    @Test
    void capsExponentialBackoffByMaxRetryBackoff() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, Duration.ofSeconds(1), DEFAULT_MAX_RETRY_AFTER);

        runBackOff(client, null, 4, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(500L, 1_000L, 1_000L, 1_000L);
    }

    @Test
    void treatsNegativeOrNullRetryBackoffAsZeroDelay() throws Exception {
        List<Long> negativeSleeps = new ArrayList<>();
        BinanceProperties.Client negative = client(
                Duration.ofMillis(-500), DEFAULT_MAX_BACKOFF, DEFAULT_MAX_RETRY_AFTER);
        runBackOff(negative, null, 2, negativeSleeps::add, negativeSleeps);
        assertThat(negativeSleeps).containsExactly(0L, 0L);

        List<Long> nullSleeps = new ArrayList<>();
        BinanceProperties.Client nullBackoff = client(null, DEFAULT_MAX_BACKOFF, DEFAULT_MAX_RETRY_AFTER);
        runBackOff(nullBackoff, null, 2, nullSleeps::add, nullSleeps);
        assertThat(nullSleeps).containsExactly(0L, 0L);
    }

    @Test
    void treatsZeroRetryBackoffAsZeroDelay() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(Duration.ZERO, DEFAULT_MAX_BACKOFF, DEFAULT_MAX_RETRY_AFTER);

        runBackOff(client, null, 2, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(0L, 0L);
    }

    @Test
    void treatsZeroMaxRetryBackoffAsZeroDelay() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, Duration.ZERO, DEFAULT_MAX_RETRY_AFTER);

        runBackOff(client, null, 3, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(0L, 0L, 0L);
    }

    @Test
    void ignoresNegativeOrNullMaxRetryBackoff() throws Exception {
        List<Long> negativeSleeps = new ArrayList<>();
        BinanceProperties.Client negative = client(
                DEFAULT_BACKOFF, Duration.ofMillis(-1), DEFAULT_MAX_RETRY_AFTER);
        runBackOff(negative, null, 3, negativeSleeps::add, negativeSleeps);
        assertThat(negativeSleeps).containsExactly(500L, 1_000L, 2_000L);

        List<Long> nullSleeps = new ArrayList<>();
        BinanceProperties.Client nullCap = client(DEFAULT_BACKOFF, null, DEFAULT_MAX_RETRY_AFTER);
        runBackOff(nullCap, null, 3, nullSleeps::add, nullSleeps);
        assertThat(nullSleeps).containsExactly(500L, 1_000L, 2_000L);
    }

    @Test
    void capsBackoffImmediatelyWhenBaseExceedsCap() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(
                Duration.ofSeconds(20), Duration.ofSeconds(1), DEFAULT_MAX_RETRY_AFTER);

        runBackOff(client, null, 2, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(1_000L, 1_000L);
    }

    @Test
    void saturatesHugeBackoffToLongMaxMillisWithoutOverflow() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(
                Duration.ofSeconds(Long.MAX_VALUE - 10), Duration.ofMillis(-1), DEFAULT_MAX_RETRY_AFTER);

        runBackOff(client, null, 3, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE);
    }

    @Test
    void clampsAttemptIndexShiftToThirtyWithoutOverflow() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(
                Duration.ofMillis(1), Duration.ofMillis(-1), DEFAULT_MAX_RETRY_AFTER);

        runBackOff(client, null, 33, sleeps::add, sleeps);

        long expectedAtCap = Duration.ofMillis(1).multipliedBy(1L << 30).toMillis();
        assertThat(sleeps).hasSize(33);
        assertThat(sleeps.subList(0, 31))
                .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(0, 30)
                        .mapToObj(i -> 1L << i)
                        .toList());
        assertThat(sleeps.get(31)).isEqualTo(expectedAtCap);
        assertThat(sleeps.get(32)).isEqualTo(expectedAtCap);
    }

    // -------------------------------------------------------- interruption/sleeper

    @Test
    void startsWithAttemptIndexZeroAndCallsSleeperWithZeroForZeroDelay() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(Duration.ZERO, DEFAULT_MAX_BACKOFF, DEFAULT_MAX_RETRY_AFTER);

        runBackOff(client, null, 1, sleeps::add, sleeps);

        assertThat(sleeps).containsExactly(0L);
    }

    @Test
    void convertsInterruptedExceptionIntoBackOffInterruptedExceptionAndRestoresInterruptFlag() {
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, DEFAULT_MAX_BACKOFF, DEFAULT_MAX_RETRY_AFTER);
        Sleeper interruptingSleeper = millis -> {
            throw new InterruptedException("test interrupt");
        };
        BinanceBackOffPolicy policy = new BinanceBackOffPolicy(client, interruptingSleeper);
        RetryContext retryContext = new RetryContextSupport(null);
        ((RetryContextSupport) retryContext).registerThrowable(
                BinanceClientException.retryable("503", 503, null, null));
        BackOffContext backOffContext = policy.start(retryContext);

        try {
            assertThatThrownBy(() -> policy.backOff(backOffContext))
                    .isInstanceOf(BackOffInterruptedException.class)
                    .hasCauseInstanceOf(InterruptedException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void backOffWithForeignContextIsNoOp() throws Exception {
        List<Long> sleeps = new ArrayList<>();
        BinanceProperties.Client client = client(DEFAULT_BACKOFF, DEFAULT_MAX_BACKOFF, DEFAULT_MAX_RETRY_AFTER);
        BinanceBackOffPolicy policy = new BinanceBackOffPolicy(client, sleeps::add);

        BackOffContext foreignContext = new BackOffContext() {
        };
        policy.backOff(foreignContext);

        assertThat(sleeps).isEmpty();
    }

    private static void runBackOff(BinanceProperties.Client client, Throwable lastThrowable, int attempts,
                                   Sleeper sleeper, List<Long> sleeps)
            throws BackOffInterruptedException {
        BinanceBackOffPolicy policy = new BinanceBackOffPolicy(client, sleeper);
        RetryContextSupport retryContext = new RetryContextSupport(null);
        retryContext.registerThrowable(lastThrowable);
        BackOffContext backOffContext = policy.start(retryContext);
        for (int i = 0; i < attempts; i++) {
            policy.backOff(backOffContext);
        }
    }

    private static BinanceProperties.Client client(Duration retryBackoff, Duration maxRetryBackoff,
                                                   Duration maxRetryAfter) {
        return new BinanceProperties.Client(
                Duration.ofSeconds(3),
                Duration.ofSeconds(5),
                3,
                retryBackoff,
                maxRetryBackoff,
                maxRetryAfter);
    }
}
