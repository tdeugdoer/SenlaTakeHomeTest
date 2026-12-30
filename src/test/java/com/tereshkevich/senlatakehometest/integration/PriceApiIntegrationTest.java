package com.tereshkevich.senlatakehometest.integration;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.scheduler.BinancePriceScheduler;
import com.tereshkevich.senlatakehometest.service.PriceService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Sql(scripts = "/sql/prices-test-data.sql")
class PriceApiIntegrationTest {

    private static final String SYMBOL = "BNBUSDT";
    private static final String PRICE = "620.123456789012345678";

    private static final WireMockServer WIREMOCK =
            new WireMockServer(WireMockConfiguration.options().dynamicPort());

    static {
        WIREMOCK.start();
    }

    @AfterAll
    static void stopWireMock() {
        WIREMOCK.stop();
    }

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("binance.base-url", () -> "http://localhost:" + WIREMOCK.port());
        registry.add("binance.scheduler.enabled", () -> "false");
        registry.add("binance.client.limits-refresh-enabled", () -> "false");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PriceService priceService;

    @Autowired
    private BinanceClient binanceClient;

    @Autowired
    private BinanceProperties properties;

    @BeforeEach
    void stubBinanceAndPersistFetchedPrice() {
        WIREMOCK.resetAll();
        WIREMOCK.stubFor(WireMock.get(WireMock.urlPathEqualTo("/api/v3/avgPrice"))
                .withQueryParam("symbol", WireMock.equalTo(SYMBOL))
                .willReturn(WireMock.aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"price\":\"" + PRICE + "\",\"mins\":5}")));

        new BinancePriceScheduler(binanceClient, priceService, properties).poll();

        WIREMOCK.verify(1, WireMock.getRequestedFor(WireMock.urlPathEqualTo("/api/v3/avgPrice"))
                .withQueryParam("symbol", WireMock.equalTo(SYMBOL)));
    }

    @Test
    void givenPersistedBinancePrice_whenGetLatestIsCalled_thenReturnsPersistedPrice() throws Exception {
        mockMvc.perform(get("/api/v1/prices/latest"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.symbol").value(SYMBOL))
                .andExpect(jsonPath("$.price").isString())
                .andExpect(jsonPath("$.price").value(PRICE))
                .andExpect(jsonPath("$.fetchedAt",
                        matchesPattern("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$")));
    }

    @Test
    void givenSeededPrices_whenGetAverageIsCalled_thenReturnsRoundedAverage() throws Exception {
        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", "2020-01-01T00:00:00Z")
                        .param("to", "2020-01-03T23:59:59Z"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.averagePrice").isNumber())
                .andExpect(content().string(containsString("\"averagePrice\":110.33333333")));
    }

    @Test
    void givenSeededPrices_whenGetPricesIsCalled_thenReturnsRequestedPageWithMetadata() throws Exception {
        mockMvc.perform(get("/api/v1/prices")
                        .param("from", "2020-01-01T00:00:00Z")
                        .param("to", "2020-01-05T23:59:59Z")
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].symbol").value(SYMBOL))
                .andExpect(jsonPath("$.items[0].price").value("150.000000000000000000"))
                .andExpect(jsonPath("$.items[0].fetchedAt").value("2020-01-05T00:00:00Z"))
                .andExpect(jsonPath("$.items[1].price").value("140.000000000000000000"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.hasNext").value(true));
    }

    @Test
    void givenSeededPrices_whenGetTrendIsCalled_thenReturnsUpwardTrend() throws Exception {
        mockMvc.perform(get("/api/v1/prices/trend")
                        .param("from", "2020-01-01T00:00:00Z")
                        .param("to", "2020-01-05T23:59:59Z"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.symbol").value(SYMBOL))
                .andExpect(jsonPath("$.start_date").value("2020-01-01"))
                .andExpect(jsonPath("$.end_date").value("2020-01-05"))
                .andExpect(jsonPath("$.trend").value("UPWARD"));
    }

}
