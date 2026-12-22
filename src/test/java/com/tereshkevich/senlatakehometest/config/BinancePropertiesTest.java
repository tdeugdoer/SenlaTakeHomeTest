package com.tereshkevich.senlatakehometest.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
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

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(BinanceProperties.class)
    static class PropertiesConfig {
    }
}
