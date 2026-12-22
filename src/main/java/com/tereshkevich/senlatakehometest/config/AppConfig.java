package com.tereshkevich.senlatakehometest.config;

import java.time.Clock;
import java.time.Duration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.backoff.Sleeper;

/**
 * Application-wide infrastructure beans that are not tied to a specific integration.
 */
@Configuration(proxyBeanMethods = false)
public class AppConfig {

    /**
     * UTC clock used for all timestamps written by the service.
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Abstraction over {@link Thread#sleep(long)} so that retry backoff can be tested without waiting.
     */
    @Bean
    public Sleeper sleeper() {
        return Thread::sleep;
    }

    /**
     * Exposes the Binance poll interval as a standalone bean so that
     * {@code @Scheduled(fixedDelayString = "#{@binancePollInterval.toMillis()}")} reads the value
     * from the already bound {@link BinanceProperties} instead of duplicating the
     * {@code binance.poll-interval} property key in the annotation.
     */
    @Bean
    public Duration binancePollInterval(BinanceProperties properties) {
        return properties.pollInterval();
    }
}
