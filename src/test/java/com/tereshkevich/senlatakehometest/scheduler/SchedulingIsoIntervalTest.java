package com.tereshkevich.senlatakehometest.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.config.AppConfig;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.service.PriceService;

class SchedulingIsoIntervalTest {

    @Test
    void springSchedulingAcceptsIso8601FixedDelayString() throws InterruptedException {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources()
                    .addFirst(new MapPropertySource("test", Map.of("binance.poll-interval", "PT0.1S")));
            context.register(SchedulingConfig.class);
            context.refresh();

            CountingTask task = context.getBean(CountingTask.class);
            awaitAtLeast(task::getCount, 2);

            assertThat(task.getCount()).isGreaterThanOrEqualTo(2);
        }
    }

    @Test
    void realBinancePriceSchedulerBeanIsTriggeredByItsScheduledAnnotation() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(RealSchedulerConfig.class, AppConfig.class);
            context.refresh();

            BinanceClient binanceClient = context.getBean(BinanceClient.class);
            verify(binanceClient, timeout(3000).atLeast(2)).fetchAvgPrice("BNBUSDT");
        }
    }

    private static void awaitAtLeast(IntSupplier count, int expected) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        while (count.getAsInt() < expected && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class SchedulingConfig {

        @Bean
        CountingTask countingTask() {
            return new CountingTask();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class RealSchedulerConfig {

        @Bean
        BinanceProperties binanceProperties() {
            return new BinanceProperties(
                    Duration.ofMillis(100),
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

        @Bean
        BinanceClient binanceClient() {
            BinanceClient client = mock(BinanceClient.class);
            when(client.fetchAvgPrice("BNBUSDT")).thenReturn(new BigDecimal("612.34500000"));
            return client;
        }

        @Bean
        PriceService priceService() {
            PriceService service = mock(PriceService.class);
            when(service.savePrice(anyString(), any()))
                    .thenAnswer(invocation -> new Price(
                            invocation.getArgument(0),
                            invocation.getArgument(1),
                            Instant.now()));
            return service;
        }

        @Bean
        BinancePriceScheduler binancePriceScheduler(
                BinanceClient binanceClient,
                PriceService priceService,
                BinanceProperties properties) {
            return new BinancePriceScheduler(binanceClient, priceService, properties);
        }
    }

    static class CountingTask {

        private final AtomicInteger count = new AtomicInteger();

        @Scheduled(fixedDelayString = "${binance.poll-interval}")
        void poll() {
            count.incrementAndGet();
        }

        int getCount() {
            return count.get();
        }
    }
}
