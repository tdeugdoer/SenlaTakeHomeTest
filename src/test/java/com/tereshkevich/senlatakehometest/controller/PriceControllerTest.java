package com.tereshkevich.senlatakehometest.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tereshkevich.senlatakehometest.dto.AveragePriceResponse;
import com.tereshkevich.senlatakehometest.dto.PricePageResponse;
import com.tereshkevich.senlatakehometest.dto.PriceResponse;
import com.tereshkevich.senlatakehometest.dto.TrendResponse;
import com.tereshkevich.senlatakehometest.dto.TrendResponse.Trend;
import com.tereshkevich.senlatakehometest.exception.InsufficientDataException;
import com.tereshkevich.senlatakehometest.exception.InvalidRequestException;
import com.tereshkevich.senlatakehometest.exception.PriceNotFoundException;
import com.tereshkevich.senlatakehometest.service.PriceService;

@WebMvcTest(PriceController.class)
@Import(PriceControllerTest.EchoController.class)
class PriceControllerTest {

    private static final Instant FROM = Instant.parse("2026-09-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-09-30T23:59:59Z");
    private static final String FROM_PARAM = "2026-09-01T00:00:00Z";
    private static final String TO_PARAM = "2026-09-30T23:59:59Z";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PriceService priceService;

    // ------------------------------------------------------------ happy paths

    @Test
    void getLatestReturnsJsonContract() throws Exception {
        given(priceService.getLatest()).willReturn(new PriceResponse(
                "BNBUSDT", new BigDecimal("612.34500000"), Instant.parse("2026-09-30T12:00:00Z")));

        mockMvc.perform(get("/api/v1/prices/latest"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.symbol").value("BNBUSDT"))
                .andExpect(jsonPath("$.price").isString())
                .andExpect(jsonPath("$.price").value("612.34500000"))
                .andExpect(jsonPath("$.fetchedAt").isString())
                .andExpect(jsonPath("$.fetchedAt").value("2026-09-30T12:00:00Z"));
    }

    @Test
    void getAverageReturnsStringPriceContract() throws Exception {
        given(priceService.getAverage(FROM, TO)).willReturn(new AveragePriceResponse(new BigDecimal("610.12345678")));

        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.averagePrice").isString())
                .andExpect(jsonPath("$.averagePrice").value("610.12345678"));

        verify(priceService).getAverage(FROM, TO);
    }

    @Test
    void pricesAreSerializedAsPlainStringsWithoutScientificNotation() throws Exception {
        // BigDecimal("0.00000001") has toString()="1E-8"; BigDecimal("1E+3") has toString()="1E+3".
        // Both must be serialized as plain decimal strings, not scientific notation.
        given(priceService.getLatest()).willReturn(new PriceResponse(
                "BNBUSDT", new BigDecimal("1E+3"), Instant.parse("2026-09-30T12:00:00Z")));
        given(priceService.getAverage(FROM, TO)).willReturn(new AveragePriceResponse(new BigDecimal("1E-8")));

        mockMvc.perform(get("/api/v1/prices/latest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").isString())
                .andExpect(jsonPath("$.price").value("1000"));

        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averagePrice").isString())
                .andExpect(jsonPath("$.averagePrice").value("0.00000001"));
    }

    @Test
    void getPricesItemsAreSerializedAsPlainStringsWithoutScientificNotation() throws Exception {
        PriceResponse item = new PriceResponse(
                "BNBUSDT", new BigDecimal("1E-8"), Instant.parse("2026-09-30T12:00:00Z"));
        given(priceService.getPrices(FROM, TO, 0, 20))
                .willReturn(new PricePageResponse(List.of(item), 0, 20, 1L, false));

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].price").isString())
                .andExpect(jsonPath("$.items[0].price").value("0.00000001"));
    }

    @Test
    void getPricesReturnsPageContractWithDefaultPagination() throws Exception {
        PriceResponse item = new PriceResponse(
                "BNBUSDT", new BigDecimal("612.34500000"), Instant.parse("2026-09-30T12:00:00Z"));
        given(priceService.getPrices(FROM, TO, 0, 20))
                .willReturn(new PricePageResponse(List.of(item), 0, 20, 135L, true));

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items[0].symbol").value("BNBUSDT"))
                .andExpect(jsonPath("$.items[0].price").isString())
                .andExpect(jsonPath("$.items[0].price").value("612.34500000"))
                .andExpect(jsonPath("$.items[0].fetchedAt").value("2026-09-30T12:00:00Z"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(135))
                .andExpect(jsonPath("$.hasNext").value(true));

        verify(priceService).getPrices(FROM, TO, 0, 20);
    }

    @Test
    void getPricesPassesPageAndSizeToService() throws Exception {
        given(priceService.getPrices(FROM, TO, 1, 5))
                .willReturn(new PricePageResponse(List.of(), 1, 5, 5L, false));

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.hasNext").value(false));

        verify(priceService).getPrices(FROM, TO, 1, 5);
    }

    @Test
    void getTrendReturnsSnakeCaseDatesAndTrendAsString() throws Exception {
        given(priceService.getTrend(FROM, TO)).willReturn(new TrendResponse(
                "BNBUSDT", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30), Trend.UPWARD));

        mockMvc.perform(get("/api/v1/prices/trend")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.symbol").value("BNBUSDT"))
                .andExpect(jsonPath("$.start_date").value("2026-09-01"))
                .andExpect(jsonPath("$.end_date").value("2026-09-30"))
                .andExpect(jsonPath("$.startDate").doesNotExist())
                .andExpect(jsonPath("$.endDate").doesNotExist())
                .andExpect(jsonPath("$.trend").isString())
                .andExpect(jsonPath("$.trend").value("UPWARD"));

        verify(priceService).getTrend(FROM, TO);
    }

    // -------------------------------------------------------------- 400 errors

    @Test
    void getAverageWithFromAfterToReturns400ProblemDetail() throws Exception {
        given(priceService.getAverage(TO, FROM))
                .willThrow(new InvalidRequestException("Parameter 'from' must not be after 'to'"));

        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", TO_PARAM)
                        .param("to", FROM_PARAM))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.detail").value("Parameter 'from' must not be after 'to'"))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/average"));
    }

    @Test
    void getAverageWithInvalidInstantReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", "not-an-instant")
                        .param("to", TO_PARAM))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'from'"));

        verifyNoInteractions(priceService);
    }

    @Test
    void getPricesWithInvalidInstantReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", "2026-13-45"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'to'"));

        verifyNoInteractions(priceService);
    }

    @Test
    void getAverageWithoutParamsReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/prices/average"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Required parameter 'from' is missing"));

        verifyNoInteractions(priceService);
    }

    @Test
    void getPricesWithoutToParamReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Required parameter 'to' is missing"));

        verifyNoInteractions(priceService);
    }

    @Test
    void getTrendWithoutParamsReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/prices/trend"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        verifyNoInteractions(priceService);
    }

    @Test
    void getPricesWithNegativePageReturns400() throws Exception {
        given(priceService.getPrices(FROM, TO, -1, 20))
                .willThrow(new InvalidRequestException("Parameter 'page' must be greater than or equal to 0"));

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.detail").value("Parameter 'page' must be greater than or equal to 0"));
    }

    @Test
    void getPricesWithZeroSizeReturns400() throws Exception {
        given(priceService.getPrices(FROM, TO, 0, 0))
                .willThrow(new InvalidRequestException("Parameter 'size' must be between 1 and 100"));

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Parameter 'size' must be between 1 and 100"));
    }

    @Test
    void getPricesWithSizeAboveLimitReturns400() throws Exception {
        given(priceService.getPrices(FROM, TO, 0, 101))
                .willThrow(new InvalidRequestException("Parameter 'size' must be between 1 and 100"));

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Parameter 'size' must be between 1 and 100"));
    }

    @Test
    void getPricesWithNonNumericPageReturns400() throws Exception {
        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'page'"));

        verifyNoInteractions(priceService);
    }

    // -------------------------------------------------------------- 404 errors

    @Test
    void getLatestWhenNoDataReturns404ProblemDetail() throws Exception {
        given(priceService.getLatest())
                .willThrow(new PriceNotFoundException("No price data found for symbol BNBUSDT"));

        mockMvc.perform(get("/api/v1/prices/latest"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.detail").value("No price data found for symbol BNBUSDT"))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/latest"));
    }

    @Test
    void getAverageWhenNoDataReturns404ProblemDetail() throws Exception {
        given(priceService.getAverage(FROM, TO))
                .willThrow(new PriceNotFoundException("No price data found for symbol BNBUSDT in the requested period"));

        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/average"));
    }

    @Test
    void getTrendWhenInsufficientDataReturns404ProblemDetail() throws Exception {
        given(priceService.getTrend(FROM, TO))
                .willThrow(new InsufficientDataException("Not enough data to calculate trend for symbol BNBUSDT"));

        mockMvc.perform(get("/api/v1/prices/trend")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.detail").value("Not enough data to calculate trend for symbol BNBUSDT"))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/trend"));
    }

    @Test
    void unexpectedExceptionReturns500WithoutLeakingInternalMessage() throws Exception {
        given(priceService.getLatest()).willThrow(new IllegalStateException("secret database details"));

        mockMvc.perform(get("/api/v1/prices/latest"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.title").value("Internal server error"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/latest"));
    }

    @Test
    void unknownPathReturns404ProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/prices/unknown"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/unknown"));
    }

    // --------------------------------------------------- framework HTTP errors

    @Test
    void unsupportedMethodReturns405ProblemDetail() throws Exception {
        mockMvc.perform(post("/api/v1/prices/latest"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", containsString("GET")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/latest"));
    }

    @Test
    void unsupportedMediaTypeReturns415ProblemDetail() throws Exception {
        mockMvc.perform(post("/api/v1/test/echo")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.instance").value("/api/v1/test/echo"));
    }

    @Test
    void errorResponseWithNullBodyReturnsStatusWithoutBody() throws Exception {
        mockMvc.perform(get("/api/v1/test/null-body-error"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(""));
    }

    @Test
    void unacceptableAcceptHeaderReturns406() throws Exception {
        given(priceService.getLatest()).willReturn(new PriceResponse(
                "BNBUSDT", new BigDecimal("612.34500000"), Instant.parse("2026-09-30T12:00:00Z")));

        mockMvc.perform(get("/api/v1/prices/latest").accept(MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable());
    }

    @RestController
    @RequestMapping("/api/v1/test")
    static class EchoController {

        @PostMapping(path = "/echo", consumes = MediaType.APPLICATION_JSON_VALUE)
        String echo(@RequestBody String body) {
            return body;
        }

        @GetMapping("/null-body-error")
        String nullBodyError() {
            throw new NullBodyErrorException();
        }
    }

    static class NullBodyErrorException extends RuntimeException implements ErrorResponse {

        @Override
        public HttpStatusCode getStatusCode() {
            return HttpStatus.BAD_REQUEST;
        }

        @Override
        public ProblemDetail getBody() {
            return null;
        }
    }
}
