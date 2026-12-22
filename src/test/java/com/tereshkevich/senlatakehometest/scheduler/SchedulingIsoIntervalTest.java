package com.tereshkevich.senlatakehometest.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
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

import com.tereshkevich.senlatakehometest.config.AppConfig;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;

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
    void scheduledDelayIsResolvedFromInjectedBinancePropertiesBean() throws InterruptedException {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.register(PropertiesSchedulingConfig.class, AppConfig.class);
            context.refresh();

            PropertiesDelayTask task = context.getBean(PropertiesDelayTask.class);
            awaitAtLeast(task::getCount, 2);

            assertThat(task.getCount()).isGreaterThanOrEqualTo(2);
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
    static class PropertiesSchedulingConfig {

        @Bean
        BinanceProperties binanceProperties() {
            return new BinanceProperties(
                    Duration.ofMillis(100),
                    "BNBUSDT",
                    "https://api.binance.com",
                    new BinanceProperties.Scheduler(false),
                    new BinanceProperties.Client(
                            Duration.ofSeconds(3),
                            Duration.ofSeconds(5),
                            3,
                            Duration.ofMillis(500),
                            Duration.ofSeconds(10),
                            Duration.ofSeconds(10)));
        }

        @Bean
        PropertiesDelayTask propertiesDelayTask() {
            return new PropertiesDelayTask();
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

    static class PropertiesDelayTask {

        private final AtomicInteger count = new AtomicInteger();

        @Scheduled(fixedDelayString = "#{@binancePollInterval.toMillis()}")
        void poll() {
            count.incrementAndGet();
        }

        int getCount() {
            return count.get();
        }
    }
}
