package com.tereshkevich.senlatakehometest.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class BinancePropertiesTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class);

    @Test
    void defaultsIncludeTenSecondMaxRetryBackoff() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(BinanceProperties.class);
            BinanceProperties.Client client = context.getBean(BinanceProperties.class).client();
            assertThat(client.maxAttempts()).isEqualTo(3);
            assertThat(client.retryBackoff()).isEqualTo(Duration.ofMillis(500));
            assertThat(client.maxRetryBackoff()).isEqualTo(Duration.ofSeconds(10));
            assertThat(client.maxRetryAfter()).isEqualTo(Duration.ofSeconds(10));
        });
    }

    @Test
    void pollIntervalDefaultsToThirtySecondsAndCanBeOverridden() {
        contextRunner.run(context -> {
            BinanceProperties properties = context.getBean(BinanceProperties.class);
            assertThat(properties.pollInterval()).isEqualTo(Duration.ofSeconds(30));
        });
        contextRunner.withPropertyValues("binance.poll-interval=PT5S")
                .run(context -> {
                    BinanceProperties properties = context.getBean(BinanceProperties.class);
                    assertThat(properties.pollInterval()).isEqualTo(Duration.ofSeconds(5));
                });
        contextRunner.withInitializer(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new SystemEnvironmentPropertySource("testEnv",
                                Map.of("BINANCE_POLL_INTERVAL", "PT0.1S"))))
                .run(context -> {
                    BinanceProperties properties = context.getBean(BinanceProperties.class);
                    assertThat(properties.pollInterval()).isEqualTo(Duration.ofMillis(100));
                });
    }

    @Test
    void maxRetryBackoffCanBeOverridden() {
        contextRunner.withPropertyValues("binance.client.max-retry-backoff=PT2S")
                .run(context -> {
                    BinanceProperties.Client client = context.getBean(BinanceProperties.class).client();
                    assertThat(client.maxRetryBackoff()).isEqualTo(Duration.ofSeconds(2));
                });
    }

    @Test
    void acceptsPositivePollIntervalsIncludingSubSecondAndOneMillisecondBoundary() {
        BinanceProperties thirtySeconds = propertiesWithPollInterval(Duration.ofSeconds(30));
        assertThat(thirtySeconds.pollInterval()).isEqualTo(Duration.ofSeconds(30));

        BinanceProperties tenthOfSecond = propertiesWithPollInterval(Duration.ofMillis(100));
        assertThat(tenthOfSecond.pollInterval()).isEqualTo(Duration.ofMillis(100));

        BinanceProperties oneMillisecond = propertiesWithPollInterval(Duration.ofMillis(1));
        assertThat(oneMillisecond.pollInterval()).isEqualTo(Duration.ofMillis(1));
    }

    @Test
    void rejectsZeroNegativeSubMillisecondAndNullPollInterval() {
        List<Duration> invalid = List.of(
                Duration.ZERO,
                Duration.ofMillis(-1),
                Duration.ofSeconds(-1),
                Duration.ofNanos(500_000)); // PT0.0005S, less than 1ms

        for (Duration interval : invalid) {
            assertThatThrownBy(() -> propertiesWithPollInterval(interval))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("binance.poll-interval must be a positive duration of at least 1ms");
        }

        assertThatThrownBy(() -> propertiesWithPollInterval(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("binance.poll-interval must be a positive duration of at least 1ms");
    }

    @Test
    void contextFailsToBindWhenPollIntervalIsZeroOrBelowOneMillisecond() {
        for (String invalidInterval : List.of("PT0S", "PT0.0005S")) {
            contextRunner.withPropertyValues("binance.poll-interval=" + invalidInterval)
                    .run(context -> {
                        assertThat(context).hasFailed();
                        Throwable failure = context.getStartupFailure();
                        assertThat(failure).isNotNull();
                        assertThat(NestedExceptionUtils.getMostSpecificCause(failure))
                                .isInstanceOf(IllegalArgumentException.class)
                                .hasMessageContaining("binance.poll-interval");
                    });
        }
    }

    private static BinanceProperties propertiesWithPollInterval(Duration pollInterval) {
        return new BinanceProperties(
                pollInterval,
                "BNBUSDT",
                "https://api.binance.com",
                new BinanceProperties.Scheduler(true),
                new BinanceProperties.Client(
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(5),
                        3,
                        Duration.ofMillis(500),
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(10)));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(BinanceProperties.class)
    static class PropertiesConfig {
    }
}
