package com.tereshkevich.senlatakehometest.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.tereshkevich.senlatakehometest.client.BinanceApiClient;
import com.tereshkevich.senlatakehometest.client.BinanceClient;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.repository.PriceRepository;
import com.tereshkevich.senlatakehometest.scheduler.BinancePriceScheduler;
import com.tereshkevich.senlatakehometest.service.PriceService;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class BinanceSchedulerIntegrationTest {

    private static final String SYMBOL = "BNBUSDT";
    private static final String AVG_PRICE_PATH = "/api/v3/avgPrice";

    private static final WireMockServer WIRE_MOCK = startWireMock();

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("binance.base-url", WIRE_MOCK::baseUrl);
        // Scheduler bean is not created, so no background polling interferes with the test;
        // the scheduler is instantiated manually and poll() is invoked explicitly.
        registry.add("binance.scheduler.enabled", () -> "false");
        registry.add("binance.symbol", () -> SYMBOL);
        registry.add("binance.client.connect-timeout", () -> "PT1S");
        registry.add("binance.client.read-timeout", () -> "PT2S");
        registry.add("binance.client.max-attempts", () -> "3");
        registry.add("binance.client.retry-backoff", () -> "PT0.01S");
        registry.add("binance.client.max-retry-after", () -> "PT2S");
    }

    @Autowired
    private BinanceClient binanceClient;

    @Autowired
    private BinanceApiClient binanceApiClient;

    @Autowired
    private PriceService priceService;

    @Autowired
    private BinanceProperties properties;

    @Autowired
    private PriceRepository priceRepository;

    private BinancePriceScheduler scheduler;

    @BeforeEach
    void setUp() {
        priceRepository.deleteAll();
        WIRE_MOCK.resetAll();
        scheduler = new BinancePriceScheduler(binanceClient, priceService, properties);
    }

    @AfterAll
    static void stopWireMock() {
        WIRE_MOCK.stop();
    }

    private static WireMockServer startWireMock() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        return server;
    }

    @Test
    void contextRegistersBinanceApiClientProxyFromImportHttpServices() {
        assertThat(binanceApiClient).isNotNull();
    }

    @Test
    void pollSuccessSavesSingleRecordWithSymbolAndPrice() {
        stubAlwaysOk("{\"mins\":5,\"price\":\"612.34500000\"}");

        scheduler.poll();

        List<Price> rows = priceRepository.findAll();
        assertThat(rows).hasSize(1);
        Price saved = rows.get(0);
        assertThat(saved.getSymbol()).isEqualTo(SYMBOL);
        assertThat(saved.getPrice()).isEqualByComparingTo("612.345");
        assertThat(saved.getPrice().toPlainString()).isEqualTo("612.34500000");
        assertThat(saved.getFetchedAt()).isNotNull();
        verifyRequests(1);
    }

    @Test
    void pollTwiceCreatesSecondRecordWithNewFetchedAt() throws InterruptedException {
        stubAlwaysOk("{\"mins\":5,\"price\":\"612.34500000\"}");

        scheduler.poll();
        Thread.sleep(25);
        scheduler.poll();

        List<Price> rows = priceRepository.findAll();
        assertThat(rows).hasSize(2);
        Instant firstFetchedAt = rows.get(0).getFetchedAt();
        Instant secondFetchedAt = rows.get(1).getFetchedAt();
        assertThat(secondFetchedAt).isAfter(firstFetchedAt);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getSymbol()).isEqualTo(SYMBOL);
            assertThat(row.getPrice()).isEqualByComparingTo("612.345");
        });
        verifyRequests(2);
    }

    @Test
    void pollRetriesOn500AndDoesNotSaveWhenAllAttemptsFail() {
        WIRE_MOCK.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(500).withBody("{\"msg\":\"internal error\"}")));

        scheduler.poll();

        assertThat(priceRepository.findAll()).isEmpty();
        verifyRequests(3);
    }

    @Test
    void pollRecoversAfter500OnSecondAttemptAndSavesRecord() {
        WIRE_MOCK.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario("retry-500")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(500).withBody("{}"))
                .willSetStateTo("success"));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario("retry-500")
                .whenScenarioStateIs("success")
                .willReturn(okResponse("{\"mins\":5,\"price\":\"612.34500000\"}")));

        scheduler.poll();

        List<Price> rows = priceRepository.findAll();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getPrice()).isEqualByComparingTo("612.345");
        verifyRequests(2);
    }

    @Test
    void pollHonoursRetryAfterOn429AndSavesAfterRetry() {
        WIRE_MOCK.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario("retry-429")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "1").withBody("{}"))
                .willSetStateTo("success"));
        WIRE_MOCK.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario("retry-429")
                .whenScenarioStateIs("success")
                .willReturn(okResponse("{\"mins\":5,\"price\":\"612.34500000\"}")));

        Instant startedAt = Instant.now();
        scheduler.poll();
        Duration elapsed = Duration.between(startedAt, Instant.now());

        List<Price> rows = priceRepository.findAll();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getPrice()).isEqualByComparingTo("612.345");
        verifyRequests(2);
        assertThat(elapsed).isGreaterThanOrEqualTo(Duration.ofMillis(800));
    }

    @Test
    void pollDoesNotRetryOn400AndDoesNotSave() {
        WIRE_MOCK.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(400).withBody("{\"code\":-1121,\"msg\":\"Invalid symbol\"}")));

        scheduler.poll();

        assertThat(priceRepository.findAll()).isEmpty();
        verifyRequests(1);
    }

    @Test
    void pollDoesNotSaveOnInvalidResponseBody() {
        stubAlwaysOk("{\"mins\":5,\"price\":\"\"}");

        scheduler.poll();

        assertThat(priceRepository.findAll()).isEmpty();
        verifyRequests(1);
    }

    private void stubAlwaysOk(String body) {
        WIRE_MOCK.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .withQueryParam("symbol", equalTo(SYMBOL))
                .willReturn(okResponse(body)));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder okResponse(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody(body);
    }

    private void verifyRequests(int expected) {
        WIRE_MOCK.verify(expected, getRequestedFor(urlPathEqualTo(AVG_PRICE_PATH))
                .withQueryParam("symbol", equalTo(SYMBOL)));
    }
}
