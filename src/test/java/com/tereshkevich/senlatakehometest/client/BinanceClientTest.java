package com.tereshkevich.senlatakehometest.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tereshkevich.senlatakehometest.dto.client.BinanceAvgPriceResponse;
import com.tereshkevich.senlatakehometest.dto.client.BinanceExchangeInfoResponse;
import com.tereshkevich.senlatakehometest.dto.client.BinanceExchangeInfoResponse.RateLimit;
import com.tereshkevich.senlatakehometest.exception.client.BinanceClientException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BinanceClientTest {

    private final ObjectMapper mapper = Jackson2ObjectMapperBuilder.json().build();

    private static RestClient.Builder localhostBuilder() {
        return RestClient.builder().baseUrl("http://localhost");
    }

    private BinanceClient clientWith(RestClient.Builder builder) {
        return new BinanceClient(builder.build(), RetryTemplate.builder().maxAttempts(1).build());
    }

    @Test
    void givenBinanceAvgPriceJson_whenDeserializedAndSerialized_thenPriceIsBigDecimalAndPlainNumber() throws Exception {
        assertThat(mapper.readValue("{\"price\":\"95000.12\",\"mins\":5}", BinanceAvgPriceResponse.class).price())
                .isEqualByComparingTo(new BigDecimal("95000.12"));
        assertThat(mapper.readValue("{\"price\":\" 95000.12 \"}", BinanceAvgPriceResponse.class).price())
                .isEqualByComparingTo(new BigDecimal("95000.12"));
        assertThat(mapper.writeValueAsString(new BinanceAvgPriceResponse(new BigDecimal("95000.12"))))
                .isEqualTo("{\"price\":95000.12}");
    }

    @Test
    void givenNullOrNonPositivePriceJson_whenDeserialized_thenThrowsBinanceClientException() {
        assertThatThrownBy(() -> mapper.readValue("{\"price\":0}", BinanceAvgPriceResponse.class))
                .rootCause()
                .isInstanceOf(BinanceClientException.class)
                .hasMessage("Binance response contains a non-positive average price");
        assertThatThrownBy(() -> mapper.readValue("{\"price\":-1}", BinanceAvgPriceResponse.class))
                .rootCause()
                .isInstanceOf(BinanceClientException.class)
                .hasMessage("Binance response contains a non-positive average price");
        assertThatThrownBy(() -> mapper.readValue("{\"price\":null}", BinanceAvgPriceResponse.class))
                .rootCause()
                .isInstanceOf(BinanceClientException.class)
                .hasMessage("Binance response does not contain an average price");
    }

    @Test
    void givenStubbedAvgPriceResponse_whenFetchAvgPrice_thenReturnsDeserializedPrice() {
        RestClient.Builder builder = localhostBuilder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://localhost/api/v3/avgPrice?symbol=BNBUSDT"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"price\":\"95000.12\",\"mins\":5}", MediaType.APPLICATION_JSON));

        BigDecimal price = clientWith(builder).fetchAvgPrice("BNBUSDT");

        assertThat(price).isEqualByComparingTo(new BigDecimal("95000.12"));
        server.verify();
    }

    @Test
    void givenNonPositivePriceInResponse_whenFetchAvgPrice_thenPropagatesDomainValidationError() {
        RestClient.Builder builder = localhostBuilder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://localhost/api/v3/avgPrice?symbol=BNBUSDT"))
                .andRespond(withSuccess("{\"price\":\"0\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> clientWith(builder).fetchAvgPrice("BNBUSDT"))
                .isInstanceOf(BinanceClientException.class)
                .hasMessage("Binance response contains a non-positive average price");
        server.verify();
    }

    @Test
    void givenInvalidPricePayload_whenFetchAvgPrice_thenWrapsConversionErrorInBinanceClientException() {
        RestClient.Builder builder = localhostBuilder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://localhost/api/v3/avgPrice?symbol=BNBUSDT"))
                .andRespond(withSuccess("{\"price\":\"abc\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> clientWith(builder).fetchAvgPrice("BNBUSDT"))
                .isInstanceOf(BinanceClientException.class)
                .hasMessage("Binance response contains an invalid payload")
                .hasCauseInstanceOf(HttpMessageConversionException.class);
        server.verify();
    }

    @Test
    void givenStubbedExchangeInfoResponse_whenFetchExchangeInfo_thenRequestsSymbolWithoutPermissionSetsAndFindsLimit() {
        RestClient.Builder builder = localhostBuilder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(
                        "http://localhost/api/v3/exchangeInfo?symbol=BNBUSDT&showPermissionSets=false"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "rateLimits": [
                            {"rateLimitType": "REQUEST_WEIGHT", "interval": "HOUR", "limit": 1200},
                            {"rateLimitType": "REQUEST_WEIGHT", "interval": "MINUTE", "limit": 0},
                            {"rateLimitType": "ORDERS", "interval": "MINUTE", "limit": 100},
                            {"rateLimitType": "REQUEST_WEIGHT", "interval": "MINUTE", "limit": 6000}
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        BinanceExchangeInfoResponse response = clientWith(builder).fetchExchangeInfo("BNBUSDT");

        assertThat(response.findRequestWeightPerMinuteLimit()).isEqualTo(OptionalInt.of(6000));
        server.verify();
    }

    @Test
    void givenNoValidRequestWeightLimit_whenFindRequestWeightPerMinuteLimit_thenReturnsEmpty() {
        assertThat(new BinanceExchangeInfoResponse(null).findRequestWeightPerMinuteLimit()).isEmpty();
        assertThat(new BinanceExchangeInfoResponse(List.of()).findRequestWeightPerMinuteLimit()).isEmpty();
        assertThat(new BinanceExchangeInfoResponse(Arrays.asList(
                null,
                new RateLimit("REQUEST_WEIGHT", "HOUR", 1200),
                new RateLimit("REQUEST_WEIGHT", "MINUTE", 0),
                new RateLimit("REQUEST_WEIGHT", "MINUTE", -1),
                new RateLimit("ORDERS", "MINUTE", 100),
                new RateLimit("ORDERS", "HOUR", 5000)))
                .findRequestWeightPerMinuteLimit()).isEmpty();
    }

    @Test
    void givenEmptyResponseBody_whenFetchAvgPrice_thenThrowsEmptyResponseException() {
        RestClient.Builder builder = localhostBuilder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://localhost/api/v3/avgPrice?symbol=BNBUSDT"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess());

        assertThatThrownBy(() -> clientWith(builder).fetchAvgPrice("BNBUSDT"))
                .isInstanceOf(BinanceClientException.class)
                .hasMessage("Binance returned an empty response");
        server.verify();
    }

}
