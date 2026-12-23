package com.tereshkevich.senlatakehometest.config;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.tags.Tag;

/**
 * OpenAPI configuration for the generated documentation (Swagger UI: {@code /swagger-ui.html},
 * raw specification: {@code /v3/api-docs}).
 *
 * <p>Metadata and endpoint documentation (tags, operation summaries/descriptions, parameter
 * descriptions and error responses in {@code application/problem+json}) are defined here
 * programmatically via {@link OpenApiCustomizer}; the controller contains only Spring MVC code.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    private static final String PROBLEM_MEDIA_TYPE = "application/problem+json";
    private static final String PROBLEM_DETAIL_SCHEMA_NAME = "ProblemDetail";
    private static final String PROBLEM_DETAIL_SCHEMA_REF =
            "#/components/schemas/" + PROBLEM_DETAIL_SCHEMA_NAME;
    private static final String TAGS_PRICES = "Prices";
    private static final String TAGS_PRICES_DESCRIPTION =
            "Stored Binance average prices for the configured symbol";

    private static final String PARAM_FROM = "from";
    private static final String PARAM_TO = "to";
    private static final String PARAM_PAGE = "page";
    private static final String PARAM_SIZE = "size";

    private static final String FROM_DESCRIPTION =
            "Period start (inclusive), ISO-8601 instant in UTC";
    private static final String TO_DESCRIPTION =
            "Period end (inclusive), ISO-8601 instant in UTC";
    private static final String PAGE_DESCRIPTION = "Zero-based page index";
    private static final String SIZE_DESCRIPTION = "Page size, 1..100";

    private static final String RESPONSE_OK = "200";
    private static final String RESPONSE_BAD_REQUEST = "400";
    private static final String RESPONSE_NOT_FOUND = "404";
    private static final String RESPONSE_SERVER_ERROR = "500";
    private static final String UNEXPECTED_SERVER_ERROR = "Unexpected server error";
    private static final String INVALID_REQUEST_PARAMETERS = "Invalid request parameters";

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

    @Bean
    public OpenApiCustomizer priceOpenApiCustomizer() {
        return openApi -> {
            if (openApi == null) {
                return;
            }
            ensureProblemDetailSchema(openApi);
            openApi.addTagsItem(new Tag()
                    .name(TAGS_PRICES)
                    .description(TAGS_PRICES_DESCRIPTION));

            customizeOperation(openApi,
                    "/api/v1/prices/latest",
                    "Latest stored price",
                    "Returns the most recently stored average price. "
                            + "404 when no data has been stored yet.",
                    Map.of(),
                    Map.of(
                            RESPONSE_OK, "Latest stored price",
                            RESPONSE_NOT_FOUND, "No price data has been stored yet",
                            RESPONSE_SERVER_ERROR, UNEXPECTED_SERVER_ERROR));

            customizeOperation(openApi,
                    "/api/v1/prices/average",
                    "Average price for a period",
                    "Returns the arithmetic mean of stored prices with fetchedAt in [from, to]. "
                            + "404 when the period contains no data.",
                    periodParameterDescriptions(),
                    Map.of(
                            RESPONSE_OK, "Average price for the period",
                            RESPONSE_BAD_REQUEST, INVALID_REQUEST_PARAMETERS,
                            RESPONSE_NOT_FOUND, "No price data in the requested period",
                            RESPONSE_SERVER_ERROR, UNEXPECTED_SERVER_ERROR));

            customizeOperation(openApi,
                    "/api/v1/prices",
                    "Paginated prices for a period",
                    "Returns stored prices with fetchedAt in [from, to], newest first. "
                            + "An empty page is returned when the period contains no data.",
                    Map.of(
                            PARAM_FROM, FROM_DESCRIPTION,
                            PARAM_TO, TO_DESCRIPTION,
                            PARAM_PAGE, PAGE_DESCRIPTION,
                            PARAM_SIZE, SIZE_DESCRIPTION),
                    Map.of(
                            RESPONSE_OK, "Requested page of prices",
                            RESPONSE_BAD_REQUEST, INVALID_REQUEST_PARAMETERS,
                            RESPONSE_SERVER_ERROR, UNEXPECTED_SERVER_ERROR));

            customizeOperation(openApi,
                    "/api/v1/prices/trend",
                    "Price trend for a period",
                    "Compares the earliest and the latest stored price in [from, to] and returns "
                            + "UPWARD, DOWNWARD or FLAT with UTC dates of those records. "
                            + "404 when there are fewer than two records in the period.",
                    periodParameterDescriptions(),
                    Map.of(
                            RESPONSE_OK, "Price trend for the period",
                            RESPONSE_BAD_REQUEST, INVALID_REQUEST_PARAMETERS,
                            RESPONSE_NOT_FOUND, "Not enough data to calculate the trend",
                            RESPONSE_SERVER_ERROR, UNEXPECTED_SERVER_ERROR));
        };
    }

    private void ensureProblemDetailSchema(OpenAPI openApi) {
        Components components = openApi.getComponents();
        if (components == null) {
            components = new Components();
            openApi.setComponents(components);
        }
        if (components.getSchemas() != null
                && components.getSchemas().containsKey(PROBLEM_DETAIL_SCHEMA_NAME)) {
            return;
        }
        Schema<?> schema = new Schema<>()
                .types(Set.of("object"))
                .description("RFC 9457 ProblemDetail error response")
                .addProperty("type", new Schema<>().types(Set.of("string")).format("uri"))
                .addProperty("title", new Schema<>().types(Set.of("string")))
                .addProperty("status", new Schema<>().types(Set.of("integer")).format("int32"))
                .addProperty("detail", new Schema<>().types(Set.of("string")))
                .addProperty("instance", new Schema<>().types(Set.of("string")).format("uri"));
        components.addSchemas(PROBLEM_DETAIL_SCHEMA_NAME, schema);
    }

    private Map<String, String> periodParameterDescriptions() {
        return Map.of(
                PARAM_FROM, FROM_DESCRIPTION,
                PARAM_TO, TO_DESCRIPTION);
    }

    private void customizeOperation(OpenAPI openApi,
            String path,
            String summary,
            String description,
            Map<String, String> parameterDescriptions,
            Map<String, String> responseDescriptions) {
        Operation operation = resolveGetOperation(openApi, path);
        if (operation == null) {
            return;
        }
        operation.setTags(List.of(TAGS_PRICES));
        operation.setSummary(summary);
        operation.setDescription(description);
        applyParameterDescriptions(operation, parameterDescriptions);
        applyResponseDescriptions(operation, responseDescriptions);
    }

    private Operation resolveGetOperation(OpenAPI openApi, String path) {
        Paths paths = openApi.getPaths();
        if (paths == null) {
            return null;
        }
        PathItem pathItem = paths.get(path);
        if (pathItem == null) {
            return null;
        }
        return pathItem.getGet();
    }

    private void applyParameterDescriptions(Operation operation,
            Map<String, String> descriptions) {
        if (descriptions.isEmpty()) {
            return;
        }
        List<Parameter> parameters = operation.getParameters();
        if (parameters == null) {
            return;
        }
        for (Parameter parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            String description = descriptions.get(parameter.getName());
            if (description != null) {
                parameter.setDescription(description);
            }
        }
    }

    private void applyResponseDescriptions(Operation operation,
            Map<String, String> responseDescriptions) {
        if (responseDescriptions.isEmpty()) {
            return;
        }
        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.setResponses(responses);
        }
        for (Map.Entry<String, String> entry : responseDescriptions.entrySet()) {
            String code = entry.getKey();
            String description = entry.getValue();
            if (code.startsWith("2")) {
                ApiResponse response = responses.get(code);
                if (response == null) {
                    response = new ApiResponse();
                    responses.put(code, response);
                }
                response.setDescription(description);
            } else {
                responses.put(code, problemResponse(description));
            }
        }
    }

    private ApiResponse problemResponse(String description) {
        MediaType mediaType = new MediaType()
                .schema(new Schema<>().$ref(PROBLEM_DETAIL_SCHEMA_REF));
        Content content = new Content()
                .addMediaType(PROBLEM_MEDIA_TYPE, mediaType);
        return new ApiResponse()
                .description(description)
                .content(content);
    }
}
