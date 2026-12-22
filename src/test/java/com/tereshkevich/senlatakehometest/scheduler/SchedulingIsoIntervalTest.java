package com.tereshkevich.senlatakehometest.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

class SchedulingIsoIntervalTest {

    @Test
    void springSchedulingAcceptsIso8601FixedDelayString() throws InterruptedException {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources()
                    .addFirst(new MapPropertySource("test", Map.of("binance.poll-interval", "PT0.1S")));
            context.register(SchedulingConfig.class);
            context.refresh();

            CountingTask task = context.getBean(CountingTask.class);
            long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
            while (task.getCount() < 2 && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }

            assertThat(task.getCount()).isGreaterThanOrEqualTo(2);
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
