package com.tereshkevich.senlatakehometest.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.tereshkevich.senlatakehometest.entity.Price;
import com.tereshkevich.senlatakehometest.repository.PriceRepository;

@SpringBootTest(properties = "binance.scheduler.enabled=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class PriceApiIntegrationTest {

    private static final String SYMBOL = "BNBUSDT";
    private static final String FROM_PARAM = "2026-09-01T00:00:00Z";
    private static final String TO_PARAM = "2026-09-30T23:59:59Z";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PriceRepository priceRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${spring.jpa.hibernate.ddl-auto}")
    private String ddlAuto;

    @BeforeEach
    void cleanDatabase() {
        priceRepository.deleteAll();
    }

    // ------------------------------------------------------ schema / liquibase

    @Test
    void liquibaseCreatesPricesTableWithExpectedColumnsTypesAndIndexes() {
        assertThat(ddlAuto).isEqualTo("validate");

        Integer appliedChangeSets = jdbcTemplate.queryForObject(
                "select count(*) from databasechangelog where id = ?",
                Integer.class, "001-create-prices-table");
        assertThat(appliedChangeSets).isEqualTo(1);

        List<String> columns = jdbcTemplate.queryForList(
                "select column_name from information_schema.columns "
                        + "where table_schema = current_schema() and table_name = 'prices' "
                        + "order by ordinal_position",
                String.class);
        assertThat(columns).containsExactly("id", "symbol", "price", "fetched_at");

        String symbolType = columnType("symbol");
        assertThat(symbolType).isEqualTo("character varying");
        Integer symbolLength = jdbcTemplate.queryForObject(
                "select character_maximum_length from information_schema.columns "
                        + "where table_schema = current_schema() and table_name = 'prices' and column_name = 'symbol'",
                Integer.class);
        assertThat(symbolLength).isEqualTo(32);

        assertThat(columnType("price")).isEqualTo("numeric");
        Integer numericPrecision = jdbcTemplate.queryForObject(
                "select numeric_precision from information_schema.columns "
                        + "where table_schema = current_schema() and table_name = 'prices' and column_name = 'price'",
                Integer.class);
        Integer numericScale = jdbcTemplate.queryForObject(
                "select numeric_scale from information_schema.columns "
                        + "where table_schema = current_schema() and table_name = 'prices' and column_name = 'price'",
                Integer.class);
        assertThat(numericPrecision).isEqualTo(38);
        assertThat(numericScale).isEqualTo(8);

        assertThat(columnType("fetched_at")).isEqualTo("timestamp with time zone");

        List<String> indexes = jdbcTemplate.queryForList(
                "select indexname from pg_indexes where schemaname = current_schema() and tablename = 'prices'",
                String.class);
        assertThat(indexes).contains("prices_pkey", "idx_prices_symbol_fetched_at", "idx_prices_fetched_at");

        List<String> symbolIndexColumns = jdbcTemplate.queryForList(
                "select a.attname from pg_index i "
                        + "join pg_class c on c.oid = i.indexrelid "
                        + "join pg_attribute a on a.attrelid = i.indrelid and a.attnum = any(i.indkey) "
                        + "where c.relname = 'idx_prices_symbol_fetched_at' "
                        + "order by array_position(i.indkey, a.attnum)",
                String.class);
        assertThat(symbolIndexColumns).containsExactly("symbol", "fetched_at");
    }

    // --------------------------------------------------------- openapi / swagger

    @Test
    void openApiDocsExposeAllPriceEndpoints() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.info.title").value("Senla Binance Price Service"))
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/trend'].get").exists());
    }

    @Test
    void openApiDocsDescribeBigDecimalPricesAsStrings() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.PriceResponse.properties.price.type").value("string"))
                .andExpect(jsonPath("$.components.schemas.AveragePriceResponse.properties.averagePrice.type")
                        .value("string"));
    }

    @Test
    void openApiDocsExposeDocumentedErrorResponses() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get.responses['200']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get.responses['500']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get.responses['404']"
                        + ".content['application/problem+json']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get.responses['500']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/trend'].get.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/prices/trend'].get.responses['404']").exists());
    }

    @Test
    void openApiDocsExposePricesTagAndDescribeEveryPriceOperation() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags[0].name").value("Prices"))
                .andExpect(jsonPath("$.tags[0].description").value(not(emptyOrNullString())))
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get.tags", contains("Prices")))
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get.summary")
                        .value("Latest stored price"))
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get.description")
                        .value(not(emptyOrNullString())))
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get.tags", contains("Prices")))
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get.summary")
                        .value("Average price for a period"))
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get.description")
                        .value(not(emptyOrNullString())))
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get.tags", contains("Prices")))
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get.summary")
                        .value("Paginated prices for a period"))
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get.description")
                        .value(not(emptyOrNullString())))
                .andExpect(jsonPath("$.paths['/api/v1/prices/trend'].get.tags", contains("Prices")))
                .andExpect(jsonPath("$.paths['/api/v1/prices/trend'].get.summary")
                        .value("Price trend for a period"))
                .andExpect(jsonPath("$.paths['/api/v1/prices/trend'].get.description")
                        .value(not(emptyOrNullString())));
    }

    @Test
    void openApiDocsDescribeEveryPriceQueryParameter() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get.parameters"
                        + "[?(@.name == 'from')].description", contains(not(emptyOrNullString()))))
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get.parameters"
                        + "[?(@.name == 'to')].description", contains(not(emptyOrNullString()))))
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get.parameters"
                        + "[?(@.name == 'from')].description", contains(not(emptyOrNullString()))))
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get.parameters"
                        + "[?(@.name == 'to')].description", contains(not(emptyOrNullString()))))
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get.parameters"
                        + "[?(@.name == 'page')].description", contains(not(emptyOrNullString()))))
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get.parameters"
                        + "[?(@.name == 'size')].description", contains(not(emptyOrNullString()))))
                .andExpect(jsonPath("$.paths['/api/v1/prices/trend'].get.parameters"
                        + "[?(@.name == 'from')].description", contains(not(emptyOrNullString()))))
                .andExpect(jsonPath("$.paths['/api/v1/prices/trend'].get.parameters"
                        + "[?(@.name == 'to')].description", contains(not(emptyOrNullString()))));
    }

    @Test
    void openApiDocsExposeProblemDetailSchemaReferencedByErrorResponses() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.ProblemDetail").exists())
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.type").value("object"))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.description")
                        .value(not(emptyOrNullString())))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.type.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.title.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.status.type")
                        .value("integer"))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.detail.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.instance.type")
                        .value("string"))
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get.responses['404']"
                        + ".content['application/problem+json'].schema['$ref']")
                        .value("#/components/schemas/ProblemDetail"))
                .andExpect(jsonPath("$.paths['/api/v1/prices/latest'].get.responses['404'].description")
                        .value(not(emptyOrNullString())))
                .andExpect(jsonPath("$.paths['/api/v1/prices/average'].get.responses['400']"
                        + ".content['application/problem+json'].schema['$ref']")
                        .value("#/components/schemas/ProblemDetail"))
                .andExpect(jsonPath("$.paths['/api/v1/prices'].get.responses['400']"
                        + ".content['application/problem+json'].schema['$ref']")
                        .value("#/components/schemas/ProblemDetail"))
                .andExpect(jsonPath("$.paths['/api/v1/prices/trend'].get.responses['404']"
                        + ".content['application/problem+json'].schema['$ref']")
                        .value("#/components/schemas/ProblemDetail"));
    }

    @Test
    void swaggerUiIsServed() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Swagger UI")));
    }

    @Test
    void swaggerUiHtmlRedirectsToIndex() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", containsString("/swagger-ui/index.html")));
    }

    // ------------------------------------------------------------------ latest

    @Test
    void getLatestReturnsMostRecentRecordForConfiguredSymbol() throws Exception {
        savePrice(SYMBOL, "610.00000000", Instant.parse("2026-09-29T10:00:00Z"));
        savePrice(SYMBOL, "620.50000000", Instant.parse("2026-09-30T12:00:00Z"));
        // newer record for another symbol must be ignored
        savePrice("ETHUSDT", "3000.00000000", Instant.parse("2026-09-30T13:00:00Z"));

        mockMvc.perform(get("/api/v1/prices/latest"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.symbol").value(SYMBOL))
                .andExpect(jsonPath("$.price").isString())
                .andExpect(jsonPath("$.price").value("620.50000000"))
                .andExpect(jsonPath("$.fetchedAt").value("2026-09-30T12:00:00Z"));
    }

    @Test
    void getLatestReturns404WhenNoData() throws Exception {
        mockMvc.perform(get("/api/v1/prices/latest"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/latest"));
    }

    // ---------------------------------------------------------------- pagination

    @Test
    void getPricesFiltersBySymbolAndInclusivePeriodAndSortsDescending() throws Exception {
        // inside [from, to], including both boundaries
        savePrice(SYMBOL, "100.00000000", Instant.parse("2026-09-01T00:00:00Z"));
        savePrice(SYMBOL, "110.00000000", Instant.parse("2026-09-15T00:00:00Z"));
        savePrice(SYMBOL, "120.00000000", Instant.parse("2026-09-30T23:59:59Z"));
        // outside the period
        savePrice(SYMBOL, "999.00000000", Instant.parse("2026-08-31T23:59:59Z"));
        savePrice(SYMBOL, "999.00000000", Instant.parse("2026-10-01T00:00:00Z"));
        // another symbol inside the period
        savePrice("ETHUSDT", "555.00000000", Instant.parse("2026-09-15T12:00:00Z"));

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].price",
                        contains("120.00000000", "110.00000000", "100.00000000")))
                .andExpect(jsonPath("$.items[*].symbol", contains(SYMBOL, SYMBOL, SYMBOL)))
                .andExpect(jsonPath("$.items[0].fetchedAt").value("2026-09-30T23:59:59Z"))
                .andExpect(jsonPath("$.items[2].fetchedAt").value("2026-09-01T00:00:00Z"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void getPricesBreaksTiesOnFetchedAtByIdDescending() throws Exception {
        Instant sameTime = Instant.parse("2026-09-10T00:00:00Z");
        savePrice(SYMBOL, "111.00000000", sameTime);
        savePrice(SYMBOL, "222.00000000", sameTime);

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].price", contains("222.00000000", "111.00000000")))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void getPricesReturnsEmptyArrayWhenPeriodHasNoData() throws Exception {
        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void getPricesPaginatesWithHasNextFlag() throws Exception {
        for (int i = 1; i <= 5; i++) {
            savePrice(SYMBOL, i + ".00000000", Instant.parse("2026-09-0" + i + "T00:00:00Z"));
        }

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[*].price", contains("5.00000000", "4.00000000")))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.hasNext").value(true));

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("page", "2")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[*].price", contains("1.00000000")))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    // ----------------------------------------------------------------- average

    @Test
    void getAverageUsesInclusivePeriodAndIgnoresOtherSymbols() throws Exception {
        savePrice(SYMBOL, "100.00000000", Instant.parse("2026-09-01T00:00:00Z"));
        savePrice(SYMBOL, "200.00000000", Instant.parse("2026-09-15T12:00:00Z"));
        savePrice(SYMBOL, "300.00000000", Instant.parse("2026-09-30T23:59:59Z"));
        savePrice(SYMBOL, "10000.00000000", Instant.parse("2026-08-31T23:59:59Z"));
        savePrice("ETHUSDT", "10000.00000000", Instant.parse("2026-09-15T12:00:00Z"));

        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.averagePrice").isString())
                .andExpect(jsonPath("$.averagePrice").value("200.00000000"));
    }

    @Test
    void getAverageRoundsHalfUpToEightDecimals() throws Exception {
        savePrice(SYMBOL, "100.00000000", Instant.parse("2026-09-01T00:00:00Z"));
        savePrice(SYMBOL, "100.00000001", Instant.parse("2026-09-02T00:00:00Z"));

        // (100.00000000 + 100.00000001) / 2 = 100.000000005 -> HALF_UP -> 100.00000001
        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averagePrice").value("100.00000001"));
    }

    @Test
    void getAverageReturns404WhenNoData() throws Exception {
        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/average"));
    }

    // ------------------------------------------------------------------- trend

    @Test
    void getTrendReturnsUpward() throws Exception {
        savePrice(SYMBOL, "100.00000000", Instant.parse("2026-09-01T10:00:00Z"));
        savePrice(SYMBOL, "120.00000000", Instant.parse("2026-09-15T10:00:00Z"));
        savePrice(SYMBOL, "150.00000000", Instant.parse("2026-09-30T23:59:59Z"));

        mockMvc.perform(get("/api/v1/prices/trend")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.symbol").value(SYMBOL))
                .andExpect(jsonPath("$.start_date").value("2026-09-01"))
                .andExpect(jsonPath("$.end_date").value("2026-09-30"))
                .andExpect(jsonPath("$.trend").value("UPWARD"));
    }

    @Test
    void getTrendReturnsDownward() throws Exception {
        savePrice(SYMBOL, "150.00000000", Instant.parse("2026-09-01T10:00:00Z"));
        savePrice(SYMBOL, "200.00000000", Instant.parse("2026-09-15T10:00:00Z"));
        savePrice(SYMBOL, "100.00000000", Instant.parse("2026-09-30T23:59:59Z"));

        mockMvc.perform(get("/api/v1/prices/trend")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.start_date").value("2026-09-01"))
                .andExpect(jsonPath("$.end_date").value("2026-09-30"))
                .andExpect(jsonPath("$.trend").value("DOWNWARD"));
    }

    @Test
    void getTrendReturnsFlat() throws Exception {
        savePrice(SYMBOL, "100.00000000", Instant.parse("2026-09-01T10:00:00Z"));
        savePrice(SYMBOL, "100.00000000", Instant.parse("2026-09-30T23:59:59Z"));

        mockMvc.perform(get("/api/v1/prices/trend")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trend").value("FLAT"));
    }

    @Test
    void getTrendReturns404WhenOnlyOneRecord() throws Exception {
        savePrice(SYMBOL, "100.00000000", Instant.parse("2026-09-10T10:00:00Z"));

        mockMvc.perform(get("/api/v1/prices/trend")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/trend"));
    }

    @Test
    void getTrendReturns404WhenNoData() throws Exception {
        mockMvc.perform(get("/api/v1/prices/trend")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // -------------------------------------------------------------- 400 errors

    @Test
    void allEndpointsReturn400WhenFromIsAfterTo() throws Exception {
        for (String path : List.of("/api/v1/prices", "/api/v1/prices/average", "/api/v1/prices/trend")) {
            mockMvc.perform(get(path)
                            .param("from", TO_PARAM)
                            .param("to", FROM_PARAM))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.title").value("Invalid request"))
                    .andExpect(jsonPath("$.instance").value(path));
        }
    }

    @Test
    void endpointsReturn400OnInvalidOrMissingInstantParams() throws Exception {
        mockMvc.perform(get("/api/v1/prices/average")
                        .param("from", "not-an-instant")
                        .param("to", TO_PARAM))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Invalid value for parameter 'from'"));

        mockMvc.perform(get("/api/v1/prices/trend")
                        .param("from", FROM_PARAM))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Required parameter 'to' is missing"));

        mockMvc.perform(get("/api/v1/prices"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Required parameter 'from' is missing"));
    }

    @Test
    void getPricesReturns400WhenPageTimesSizeOverflowsInt() throws Exception {
        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("page", "1000000000")
                        .param("size", "3"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.detail").value(containsString("page")))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices"));
    }

    // ------------------------------------------------------- framework errors

    @Test
    void unknownPathReturns404ProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/unknown"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not found"))
                .andExpect(jsonPath("$.instance").value("/api/v1/unknown"));
    }

    @Test
    void unsupportedMethodReturns405ProblemDetailWithAllowHeader() throws Exception {
        mockMvc.perform(post("/api/v1/prices/latest"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", containsString("GET")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.instance").value("/api/v1/prices/latest"));
    }

    @Test
    void getPricesReturns400OnInvalidPagination() throws Exception {
        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Invalid request"));

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("size", "0"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/prices")
                        .param("from", FROM_PARAM)
                        .param("to", TO_PARAM)
                        .param("size", "101"))
                .andExpect(status().isBadRequest());
    }

    // ----------------------------------------------------------------- helpers

    private void savePrice(String symbol, String price, Instant fetchedAt) {
        priceRepository.save(new Price(symbol, new BigDecimal(price), fetchedAt));
    }

    private String columnType(String columnName) {
        return jdbcTemplate.queryForObject(
                "select data_type from information_schema.columns "
                        + "where table_schema = current_schema() and table_name = 'prices' and column_name = ?",
                String.class,
                columnName);
    }
}
