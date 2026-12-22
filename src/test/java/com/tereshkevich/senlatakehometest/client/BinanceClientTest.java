package com.tereshkevich.senlatakehometest.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.retry.RetryOperations;
import org.springframework.retry.backoff.Sleeper;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.tereshkevich.senlatakehometest.config.BinanceClientConfig;
import com.tereshkevich.senlatakehometest.config.BinanceProperties;
import com.tereshkevich.senlatakehometest.config.BinanceRetryConfig;

class BinanceClientTest {

    private static final String SYMBOL = "BNBUSDT";
    private static final String AVG_PRICE_PATH = "/api/v3/avgPrice";
    private static final Instant FIXED_NOW = Instant.parse("2026-09-30T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private static final Duration DEFAULT_BACKOFF = Duration.ofMillis(500);
    private static final Duration DEFAULT_MAX_RETRY_AFTER = Duration.ofSeconds(10);
    private static final Duration DEFAULT_MAX_RETRY_BACKOFF = Duration.ofSeconds(10);
    private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(2);

    private WireMockServer wireMock;
    private final List<Long> sleeps = new ArrayList<>();
    private final Sleeper recordingSleeper = sleeps::add;

    @BeforeEach
    void setUp() {
        wireMock = new WireMockServer(options().dynamicPort());
        wireMock.start();
    }

    @AfterEach
    void tearDown() {
        if (wireMock != null) {
            wireMock.stop();
        }
    }

    // -------------------------------------------------------------- happy path

    @Test
    void fetchAvgPriceReturnsBigDecimalFromJsonResponse() {
        stubOk("{\"mins\":5,\"price\":\"612.34500000\"}");

        BigDecimal price = defaultClient().fetchAvgPrice(SYMBOL);

        assertThat(price).isEqualTo(new BigDecimal("612.34500000"));
        assertThat(price.scale()).isEqualTo(8);
        assertThat(sleeps).isEmpty();
        verifyRequestCount(1);
    }

    @Test
    void fetchAvgPriceIgnoresUnknownFieldsAndTrimsPrice() {
        stubOk("{\"mins\":5,\"price\":\" 612.34500000 \",\"closeTime\":1700000000000}");

        BigDecimal price = defaultClient().fetchAvgPrice(SYMBOL);

        assertThat(price).isEqualTo(new BigDecimal("612.34500000"));
        verifyRequestCount(1);
    }

    // ------------------------------------------------------------- 5xx retries

    @Test
    void fetchAvgPriceRetriesOn500AndSucceedsOnSecondAttempt() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario("retry-500")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(500).withBody("{\"msg\":\"internal error\"}"))
                .willSetStateTo("success"));
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario("retry-500")
                .whenScenarioStateIs("success")
                .willReturn(jsonResponse(200, "{\"mins\":5,\"price\":\"612.34500000\"}")));

        BigDecimal price = defaultClient().fetchAvgPrice(SYMBOL);

        assertThat(price).isEqualTo(new BigDecimal("612.34500000"));
        assertThat(sleeps).containsExactly(500L);
        verifyRequestCount(2);
    }

    @Test
    void fetchAvgPriceThrowsAfterMaxAttemptsWithExponentialBackoff() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(503).withBody("service unavailable")));

        assertThatThrownBy(() -> defaultClient().fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class)
                .satisfies(ex -> {
                    BinanceClientException clientEx = (BinanceClientException) ex;
                    assertThat(clientEx.isRetryable()).isTrue();
                    assertThat(clientEx.getStatusCode()).isEqualTo(503);
                });

        assertThat(sleeps).containsExactly(500L, 1_000L);
        verifyRequestCount(3);
    }

    @Test
    void fetchAvgPriceCapsExponentialBackoffByMaxRetryBackoff() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(503).withBody("service unavailable")));

        BinanceClient client = createClient(4, DEFAULT_BACKOFF, DEFAULT_MAX_RETRY_AFTER,
                Duration.ofSeconds(1), DEFAULT_READ_TIMEOUT);

        assertThatThrownBy(() -> client.fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class);

        assertThat(sleeps).containsExactly(500L, 1_000L, 1_000L);
        verifyRequestCount(4);
    }

    @Test
    void fetchAvgPriceTreatsNegativeBackoffAsZeroDelay() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(503).withBody("service unavailable")));

        BinanceClient client = createClient(3, Duration.ofMillis(-500), DEFAULT_MAX_RETRY_AFTER,
                DEFAULT_MAX_RETRY_BACKOFF, DEFAULT_READ_TIMEOUT);

        assertThatThrownBy(() -> client.fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class);

        assertThat(sleeps).containsExactly(0L, 0L);
        verifyRequestCount(3);
    }

    @Test
    void fetchAvgPriceTreatsZeroMaxRetryBackoffAsZeroDelayCap() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(503).withBody("service unavailable")));

        BinanceClient client = createClient(3, DEFAULT_BACKOFF, DEFAULT_MAX_RETRY_AFTER,
                Duration.ZERO, DEFAULT_READ_TIMEOUT);

        assertThatThrownBy(() -> client.fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class);

        assertThat(sleeps).containsExactly(0L, 0L);
        verifyRequestCount(3);
    }

    @Test
    void fetchAvgPriceCapsBackoffImmediatelyWhenBaseBackoffExceedsCap() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(503).withBody("service unavailable")));

        BinanceClient client = createClient(3, Duration.ofSeconds(20), DEFAULT_MAX_RETRY_AFTER,
                Duration.ofSeconds(1), DEFAULT_READ_TIMEOUT);

        assertThatThrownBy(() -> client.fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class);

        assertThat(sleeps).containsExactly(1_000L, 1_000L);
        verifyRequestCount(3);
    }

    @Test
    void fetchAvgPriceDoesNotOverflowWithHugeBackoffAndNoCap() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(503).withBody("service unavailable")));

        Duration hugeBackoff = Duration.ofSeconds(Long.MAX_VALUE - 10);
        BinanceClient client = createClient(4, hugeBackoff, DEFAULT_MAX_RETRY_AFTER,
                Duration.ofMillis(-1), DEFAULT_READ_TIMEOUT);

        assertThatThrownBy(() -> client.fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class);

        assertThat(sleeps).containsExactly(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE);
        verifyRequestCount(4);
    }

    // ------------------------------------------------------------- 429 handling

    @Test
    void fetchAvgPriceHonoursRetryAfterSecondsOn429() {
        stubSequence("retry-429-seconds",
                aResponse().withStatus(429).withHeader("Retry-After", "2").withBody("{\"msg\":\"too many requests\"}"),
                jsonResponse(200, "{\"mins\":5,\"price\":\"612.34500000\"}"));

        BigDecimal price = defaultClient().fetchAvgPrice(SYMBOL);

        assertThat(price).isEqualTo(new BigDecimal("612.34500000"));
        assertThat(sleeps).containsExactly(2_000L);
        verifyRequestCount(2);
    }

    @Test
    void fetchAvgPriceCapsRetryAfterByMaxRetryAfter() {
        stubSequence("retry-429-capped",
                aResponse().withStatus(429).withHeader("Retry-After", "60").withBody("{\"msg\":\"too many requests\"}"),
                jsonResponse(200, "{\"mins\":5,\"price\":\"612.34500000\"}"));

        BigDecimal price = defaultClient().fetchAvgPrice(SYMBOL);

        assertThat(price).isEqualTo(new BigDecimal("612.34500000"));
        assertThat(sleeps).containsExactly(10_000L);
        verifyRequestCount(2);
    }

    @Test
    void fetchAvgPriceHonoursRetryAfterHttpDate() {
        String retryAt = DateTimeFormatter.RFC_1123_DATE_TIME
                .format(FIXED_NOW.plusSeconds(5).atZone(ZoneOffset.UTC));
        stubSequence("retry-429-date",
                aResponse().withStatus(429).withHeader("Retry-After", retryAt).withBody("{}"),
                jsonResponse(200, "{\"mins\":5,\"price\":\"612.34500000\"}"));

        BigDecimal price = defaultClient().fetchAvgPrice(SYMBOL);

        assertThat(price).isEqualTo(new BigDecimal("612.34500000"));
        assertThat(sleeps).containsExactly(5_000L);
        verifyRequestCount(2);
    }

    @Test
    void fetchAvgPriceFallsBackToBackoffWhenRetryAfterIsUnparseable() {
        stubSequence("retry-429-garbage",
                aResponse().withStatus(429).withHeader("Retry-After", "soon").withBody("{}"),
                jsonResponse(200, "{\"mins\":5,\"price\":\"612.34500000\"}"));

        BigDecimal price = defaultClient().fetchAvgPrice(SYMBOL);

        assertThat(price).isEqualTo(new BigDecimal("612.34500000"));
        assertThat(sleeps).containsExactly(500L);
        verifyRequestCount(2);
    }

    @Test
    void fetchAvgPriceIgnoresNegativeMaxRetryAfterOn429() {
        stubSequence("retry-429-negative-max",
                aResponse().withStatus(429).withHeader("Retry-After", "1").withBody("{}"),
                jsonResponse(200, "{\"mins\":5,\"price\":\"612.34500000\"}"));

        BinanceClient client = createClient(2, DEFAULT_BACKOFF, Duration.ofSeconds(-5),
                DEFAULT_MAX_RETRY_BACKOFF, DEFAULT_READ_TIMEOUT);

        BigDecimal price = client.fetchAvgPrice(SYMBOL);

        assertThat(price).isEqualTo(new BigDecimal("612.34500000"));
        assertThat(sleeps).containsExactly(1_000L);
        verifyRequestCount(2);
    }

    @Test
    void fetchAvgPriceThrowsAfterRepeated429() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "1").withBody("{}")));

        assertThatThrownBy(() -> defaultClient().fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class)
                .satisfies(ex -> {
                    BinanceClientException clientEx = (BinanceClientException) ex;
                    assertThat(clientEx.isRetryable()).isTrue();
                    assertThat(clientEx.getStatusCode()).isEqualTo(429);
                });

        assertThat(sleeps).containsExactly(1_000L, 1_000L);
        verifyRequestCount(3);
    }

    // -------------------------------------------------- non-retryable and errors

    @Test
    void fetchAvgPriceStopsRetryingAndRestoresInterruptFlagWhenSleeperIsInterrupted() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(503).withBody("service unavailable")));
        Sleeper interruptingSleeper = millis -> {
            throw new InterruptedException("test interrupt");
        };
        BinanceClient client = createClient(3, DEFAULT_BACKOFF, DEFAULT_MAX_RETRY_AFTER,
                DEFAULT_MAX_RETRY_BACKOFF, DEFAULT_READ_TIMEOUT, interruptingSleeper);

        try {
            assertThatThrownBy(() -> client.fetchAvgPrice(SYMBOL))
                    .isInstanceOf(BinanceClientException.class)
                    .satisfies(ex -> {
                        BinanceClientException clientEx = (BinanceClientException) ex;
                        assertThat(clientEx.isRetryable()).isFalse();
                        assertThat(clientEx.getMessage()).contains("Interrupted");
                        assertThat(clientEx.getCause()).isNotNull();
                    });

            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            verifyRequestCount(1);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void fetchAvgPriceDoesNotRetryOn400ClientError() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(aResponse().withStatus(400).withBody("{\"code\":-1121,\"msg\":\"Invalid symbol\"}")));

        assertThatThrownBy(() -> defaultClient().fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class)
                .satisfies(ex -> {
                    BinanceClientException clientEx = (BinanceClientException) ex;
                    assertThat(clientEx.isRetryable()).isFalse();
                    assertThat(clientEx.getStatusCode()).isEqualTo(400);
                    assertThat(clientEx.getMessage()).contains("400");
                });

        assertThat(sleeps).isEmpty();
        verifyRequestCount(1);
    }

    @Test
    void fetchAvgPriceThrowsNonRetryableOnInvalidJson() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(jsonResponse(200, "not-a-json")));

        assertThatThrownBy(() -> defaultClient().fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class)
                .satisfies(ex -> assertThat(((BinanceClientException) ex).isRetryable()).isFalse());

        assertThat(sleeps).isEmpty();
        verifyRequestCount(1);
    }

    @Test
    void fetchAvgPriceThrowsNonRetryableOnEmptyPrice() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(jsonResponse(200, "{\"mins\":5,\"price\":\"   \"}")));

        assertThatThrownBy(() -> defaultClient().fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class)
                .hasMessageContaining("does not contain an average price")
                .satisfies(ex -> assertThat(((BinanceClientException) ex).isRetryable()).isFalse());

        assertThat(sleeps).isEmpty();
        verifyRequestCount(1);
    }

    @Test
    void fetchAvgPriceThrowsNonRetryableWhenPriceIsMissing() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(jsonResponse(200, "{\"mins\":5}")));

        assertThatThrownBy(() -> defaultClient().fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class)
                .hasMessageContaining("does not contain an average price")
                .satisfies(ex -> assertThat(((BinanceClientException) ex).isRetryable()).isFalse());

        verifyRequestCount(1);
    }

    @Test
    void fetchAvgPriceThrowsNonRetryableOnNonNumericPrice() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(jsonResponse(200, "{\"mins\":5,\"price\":\"abc\"}")));

        assertThatThrownBy(() -> defaultClient().fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class)
                .hasMessageContaining("invalid average price")
                .satisfies(ex -> assertThat(((BinanceClientException) ex).isRetryable()).isFalse());

        verifyRequestCount(1);
    }

    // ----------------------------------------------------------------- timeouts

    @Test
    void fetchAvgPriceThrowsRetryableExceptionOnReadTimeout() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .willReturn(jsonResponse(200, "{\"mins\":5,\"price\":\"612.34500000\"}")
                        .withFixedDelay(1500)));

        BinanceClient client = createClient(1, DEFAULT_BACKOFF, DEFAULT_MAX_RETRY_AFTER,
                DEFAULT_MAX_RETRY_BACKOFF, Duration.ofMillis(250));

        assertThatThrownBy(() -> client.fetchAvgPrice(SYMBOL))
                .isInstanceOf(BinanceClientException.class)
                .hasMessageContaining("timeout")
                .satisfies(ex -> {
                    BinanceClientException clientEx = (BinanceClientException) ex;
                    assertThat(clientEx.isRetryable()).isTrue();
                    assertThat(clientEx.getStatusCode()).isNull();
                    assertThat(clientEx.getCause()).isInstanceOf(ResourceAccessException.class);
                });

        assertThat(sleeps).isEmpty();
        verifyRequestCount(1);
    }

    @Test
    void fetchAvgPriceRetriesAfterReadTimeoutAndSucceedsOnSecondAttempt() {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario("retry-timeout")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(jsonResponse(200, "{\"mins\":5,\"price\":\"1.00000000\"}")
                        .withFixedDelay(1500))
                .willSetStateTo("success"));
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario("retry-timeout")
                .whenScenarioStateIs("success")
                .willReturn(jsonResponse(200, "{\"mins\":5,\"price\":\"612.34500000\"}")));

        BinanceClient client = createClient(2, DEFAULT_BACKOFF, DEFAULT_MAX_RETRY_AFTER,
                DEFAULT_MAX_RETRY_BACKOFF, Duration.ofMillis(250));

        BigDecimal price = client.fetchAvgPrice(SYMBOL);

        assertThat(price).isEqualTo(new BigDecimal("612.34500000"));
        assertThat(sleeps).containsExactly(500L);
        verifyRequestCount(2);
    }

    // ------------------------------------------------------------------ helpers

    private BinanceClient defaultClient() {
        return createClient(3, DEFAULT_BACKOFF, DEFAULT_MAX_RETRY_AFTER, DEFAULT_MAX_RETRY_BACKOFF,
                DEFAULT_READ_TIMEOUT);
    }

    private BinanceClient createClient(int maxAttempts, Duration backoff, Duration maxRetryAfter,
                                       Duration maxRetryBackoff, Duration readTimeout) {
        return createClient(maxAttempts, backoff, maxRetryAfter, maxRetryBackoff, readTimeout,
                recordingSleeper);
    }

    private BinanceClient createClient(int maxAttempts, Duration backoff, Duration maxRetryAfter,
                                       Duration maxRetryBackoff, Duration readTimeout, Sleeper sleeper) {
        BinanceProperties properties = new BinanceProperties(
                Duration.ofSeconds(30),
                SYMBOL,
                wireMock.baseUrl(),
                new BinanceProperties.Scheduler(false),
                new BinanceProperties.Client(
                        Duration.ofSeconds(1),
                        readTimeout,
                        maxAttempts,
                        backoff,
                        maxRetryBackoff,
                        maxRetryAfter));
        RestClient restClient = BinanceClientConfig.buildRestClient(properties);
        RestClientAdapter adapter = RestClientAdapter.create(restClient);
        HttpServiceProxyFactory factory = HttpServiceProxyFactory.builderFor(adapter).build();
        BinanceApiClient apiClient = factory.createClient(BinanceApiClient.class);
        RetryOperations retryOperations = new BinanceRetryConfig()
                .binanceRetryTemplate(properties, sleeper);
        return new BinanceClient(apiClient, properties, FIXED_CLOCK, retryOperations);
    }

    private void stubOk(String body) {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .withQueryParam("symbol", equalTo(SYMBOL))
                .willReturn(jsonResponse(200, body)));
    }

    private void stubSequence(String scenarioName,
                              com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder firstResponse,
                              com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder secondResponse) {
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario(scenarioName)
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(firstResponse)
                .willSetStateTo("second"));
        wireMock.stubFor(get(urlPathEqualTo(AVG_PRICE_PATH))
                .inScenario(scenarioName)
                .whenScenarioStateIs("second")
                .willReturn(secondResponse));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder jsonResponse(int status,
                                                                                                String body) {
        return aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withBody(body);
    }

    private void verifyRequestCount(int expected) {
        wireMock.verify(expected, getRequestedFor(urlPathEqualTo(AVG_PRICE_PATH))
                .withQueryParam("symbol", equalTo(SYMBOL)));
    }
}
