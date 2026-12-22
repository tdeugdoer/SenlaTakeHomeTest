package com.tereshkevich.senlatakehometest.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;

/**
 * OpenAPI metadata for the generated documentation (Swagger UI: {@code /swagger-ui.html},
 * raw specification: {@code /v3/api-docs}).
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI senlaOpenApi() {
        return new OpenAPI().info(new Info()
                .title("Senla Binance Price Service")
                .version("v1")
                .description("""
                        REST API over the average Binance price polled from `/api/v3/avgPrice`
                        and stored in PostgreSQL.

                        All timestamps are ISO-8601 instants in UTC. Prices are returned as JSON
                        strings to preserve decimal precision. Errors follow RFC 9457 (ProblemDetail).
                        """));
    }
}
