package com.tereshkevich.senlatakehometest.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.backoff.Sleeper;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

@Configuration(proxyBeanMethods = false)
public class BinanceRetryConfig {

    @Bean
    public RetryTemplate binanceRetryTemplate(BinanceProperties properties, Sleeper sleeper) {
        BinanceProperties.Client client = properties.client();

        ExponentialBackOffPolicy backOff = new ExponentialBackOffPolicy();
        backOff.setInitialInterval(client.retryBackoff().toMillis());
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(client.maxRetryBackoff().toMillis());
        backOff.setSleeper(sleeper);

        RetryTemplate template = RetryTemplate.builder()
                .maxAttempts(client.maxAttempts())
                .retryOn(t -> t instanceof ResourceAccessException
                        || (t instanceof RestClientResponseException ex && ex.getStatusCode().is5xxServerError()))
                .customBackoff(backOff)
                .build();
        template.setThrowLastExceptionOnExhausted(true);

        return template;
    }

}
