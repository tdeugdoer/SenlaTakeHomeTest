package com.tereshkevich.senlatakehometest.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.backoff.Sleeper;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
public class AppConfig {

    /**
     * Provides the UTC clock used for price timestamps.
     */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Provides a sleeper backed by {@link Thread#sleep(long)}.
     */
    @Bean
    public Sleeper sleeper() {
        return Thread::sleep;
    }

}
