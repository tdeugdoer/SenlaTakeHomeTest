package com.tereshkevich.senlatakehometest.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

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
