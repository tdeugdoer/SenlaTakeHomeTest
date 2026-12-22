package com.tereshkevich.senlatakehometest.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.backoff.Sleeper;
import org.springframework.retry.support.RetryTemplate;

import com.tereshkevich.senlatakehometest.client.BinanceBackOffPolicy;
import com.tereshkevich.senlatakehometest.client.BinanceClientException;

@Configuration(proxyBeanMethods = false)
public class BinanceRetryConfig {

    @Bean
    public RetryTemplate binanceRetryTemplate(BinanceProperties properties, Sleeper sleeper) {
        int maxAttempts = Math.max(1, properties.client().maxAttempts());
        RetryTemplate template = RetryTemplate.builder()
                .maxAttempts(maxAttempts)
                .retryOn(t -> t instanceof BinanceClientException ex && ex.isRetryable())
                .customBackoff(new BinanceBackOffPolicy(properties.client(), sleeper))
                .build();
        template.setThrowLastExceptionOnExhausted(true);
        return template;
    }
}
