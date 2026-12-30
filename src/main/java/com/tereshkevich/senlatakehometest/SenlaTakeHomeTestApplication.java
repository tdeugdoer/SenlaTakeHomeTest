package com.tereshkevich.senlatakehometest;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Application entry point.
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class SenlaTakeHomeTestApplication {

    public static void main(String[] args) {
        SpringApplication.run(SenlaTakeHomeTestApplication.class, args);
    }

}
