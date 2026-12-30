# SenlaTakeHomeTest — Binance average price collection and analysis service

The service periodically requests the average price of a trading pair from Binance
(`https://api.binance.com/api/v3/avgPrice`), stores the values in PostgreSQL and exposes them through a REST API.

## Stack

- Java 21
- Spring Boot 3.5.16 (Core, Spring MVC `RestClient`, Data JPA, Validation, Scheduling)
- Spring Retry (`RetryTemplate`, `ExponentialBackOffPolicy`, `Sleeper`)
- PostgreSQL 17
- Liquibase
- Lombok (`@Slf4j`, `@RequiredArgsConstructor`, `@Getter`)
- JUnit 5, Mockito, Testcontainers, WireMock
- Docker, Docker Compose
- Gradle 8.14, Git

## Architecture

- `controller` — REST controllers, request parameter validation, error handling (`ProblemDetail`)
- `service` — business logic: average price, pagination, trend
- `client` — Binance HTTP client: `RestClient binanceRestClient` bean (configured in `BinanceClientConfig`), `BinanceClient`
  (calls `/api/v3/avgPrice` and `/api/v3/exchangeInfo` through `RetryOperations`), shared limiter `BinanceRateLimiter`
  and HTTP interceptor `BinanceRateLimitInterceptor`
- `config` — properties (`BinanceProperties`), Binance HTTP client (`BinanceClientConfig`), retries (`BinanceRetryConfig`),
  shared beans (`AppConfig`)
- `scheduler` — scheduled Binance price polling (`BinancePriceScheduler`) and rate limit refresh (`BinanceLimitsService`)
- `util` — rate-limit helpers (`BinanceRateLimitUtils`)
- `repository` — data access (Spring Data JPA); the average is calculated with a single aggregate `count` + `sum` query
  projected into `PriceRepository.PriceAggregate`
- `entity` / `dto` — database entities and API response models (mapping via `PriceResponse.from` and
  `PricePageResponse.from`)

Prices are stored as `BigDecimal`, timestamps as `Instant` (UTC).
Read-only queries `latest` and `average` run in a plain read-only transaction (one SQL query); `prices` and `trend`
need consistent results from two queries (page content + count, earliest + latest record) and therefore run in a
read-only transaction with `REPEATABLE_READ` isolation.
Logging uses SLF4J via Lombok `@Slf4j`. Expected Binance failures are logged at `WARN` without a stacktrace, unexpected
errors at `ERROR` with a stacktrace.

`BinanceProperties` is validated at startup with Bean Validation (`@Validated`, `@NotNull`, `@NotBlank`, `@Size`,
`@Min`, `@Max`, `@DurationMin`, `@URL` for the base URL and `@AssertTrue` for `maxRetryBackoff >= retryBackoff`);
invalid values fail property binding during application startup.

## Running

### Requirements

- Docker and Docker Compose (for `docker compose up`)
- Java 21 (provided by the Gradle toolchain) for local runs

### Quick start

```bash
docker compose up
```

The `app` service uses the published image `tdeugdoer/senla-take-home-test:latest`. To rebuild it locally, run
`docker build -t tdeugdoer/senla-take-home-test:latest .`.

The service is available at `http://localhost:8080`.
`SERVER_PORT` controls the published host port; inside the container the application listens on `8080`.

After startup, the service periodically polls Binance and stores records in the database. The first data appears after
the first successful poll.

PostgreSQL from `docker-compose.yml` publishes its port only on localhost (`127.0.0.1:5432`).

The `app` service in `docker-compose.yml` explicitly receives only database connection variables (`DB_URL`,
`DB_USERNAME`, `DB_PASSWORD`); Binance settings use the defaults from `application.yaml` and `BinanceProperties`.
To override them in Docker Compose, add the desired variables to `app.environment` or an `env_file`.

### Local run without Docker

1. Start PostgreSQL (for example, `docker compose up -d postgres`).
2. Set database connection environment variables if needed (see below).
3. Run:

```bash
./gradlew bootRun
```

## Environment variables

| Variable                                 | Description                                                                                            | Default                                  |
|------------------------------------------|--------------------------------------------------------------------------------------------------------|------------------------------------------|
| `BINANCE_POLL_INTERVAL`                  | Binance polling interval as ISO-8601 `Duration`, at least 1 ms, for example `PT30S`                    | `PT30S`                                  |
| `BINANCE_SYMBOL`                         | Trading pair to poll (up to 32 characters)                                                             | `BNBUSDT`                                |
| `BINANCE_BASE_URL`                       | Base URL of the Binance API; must be an absolute http/https URL                                        | `https://api.binance.com`                |
| `BINANCE_SCHEDULER_ENABLED`              | Whether scheduled Binance polling is enabled                                                           | `true`                                   |
| `DB_URL`                                 | PostgreSQL JDBC URL                                                                                    | `jdbc:postgresql://localhost:5432/senla` |
| `DB_USERNAME`                            | Database user                                                                                          | `senla`                                  |
| `DB_PASSWORD`                            | Database password                                                                                      | `senla`                                  |
| `SERVER_PORT`                            | HTTP server port (for Docker Compose: published host port)                                             | `8080`                                   |
| `BINANCE_CLIENT_CONNECT_TIMEOUT`         | Binance connection timeout as ISO-8601 `Duration`, at least 1 ms                                       | `PT3S`                                   |
| `BINANCE_CLIENT_READ_TIMEOUT`            | Binance response read timeout as ISO-8601 `Duration`, at least 1 ms                                    | `PT5S`                                   |
| `BINANCE_CLIENT_MAX_ATTEMPTS`            | Maximum number of Binance request attempts (`>= 1`)                                                    | `3`                                      |
| `BINANCE_CLIENT_RETRY_BACKOFF`           | Initial retry delay as ISO-8601 `Duration`, at least 1 ms                                              | `PT0.5S`                                 |
| `BINANCE_CLIENT_MAX_RETRY_BACKOFF`       | Maximum retry delay as ISO-8601 `Duration`, not less than `retry-backoff`                              | `PT10S`                                  |
| `BINANCE_CLIENT_LIMITS_REFRESH_INTERVAL` | Rate limit refresh interval as ISO-8601 `Duration`, at least 1 ms                                      | `PT3H`                                   |
| `BINANCE_CLIENT_LIMITS_REFRESH_ENABLED`  | Whether limits are loaded from `exchangeInfo`                                                          | `true`                                   |
| `BINANCE_CLIENT_WEIGHT_SAFETY_PERCENT`   | Used-weight safety threshold in percent of the limit (`1..100`)                                        | `90`                                     |

Binance client settings override the values from `application.yaml` through Spring Boot relaxed binding; the defaults
above are also defined in `application.yaml` and `BinanceProperties`.

## REST API

All timestamps are ISO-8601 UTC instants, for example `2026-09-01T00:00:00Z`. The `[from, to]` period includes both
boundaries. If `from` is after `to`, the API returns `400 Bad Request`.

`fetchedAt` is stored and returned in UTC with second precision (`YYYY-MM-DDTHH:mm:ssZ`): on save,
`Instant.now(clock)` is truncated to seconds.

In `average`, `averagePrice` is a plain JSON number without quotes and without scientific notation: a `BigDecimal`
with scale 8 is serialized by Jackson as a number, and `spring.jackson.generator.write-bigdecimal-as-plain: true` in
`application.yaml` guarantees plain representation without an exponent.
In `latest` and `items`, `price` is a plain decimal string (`BigDecimal.toPlainString()`, no exponent), because it is
stored in the database as `NUMERIC(38,18)` and returned with 18 decimal places.

If there is no data for `latest`, `average` or `trend`, the API returns `404 Not Found`.

### 1. Latest stored record

```http
GET /api/v1/prices/latest
```

Response:

```json
{
  "symbol": "BNBUSDT",
  "price": "612.345000000000000000",
  "fetchedAt": "2026-09-30T12:00:00Z"
}
```

### 2. Average price for a period

```http
GET /api/v1/prices/average?from=2026-09-01T00:00:00Z&to=2026-09-30T23:59:59Z
```

Response:

```json
{
  "averagePrice": 610.12345679
}
```

`averagePrice` is the arithmetic mean of the stored prices in the period with scale 8 and `HALF_UP` rounding.

### 3. Records for a period with pagination

```http
GET /api/v1/prices?from=2026-09-01T00:00:00Z&to=2026-09-30T23:59:59Z&page=0&size=20
```

Parameters:

- `page` — zero-based page index (`>= 0`, default `0`)
- `size` — page size from `1` to `100` (default `20`)

Invalid `page`/`size` values (including out-of-range values or `page * size` overflow) produce `400 Bad Request`.
If the period contains no records, the API returns `200 OK` with an empty `items` array and `totalElements = 0`.

Records are sorted by fetch time descending.

Response:

```json
{
  "items": [
    {
      "symbol": "BNBUSDT",
      "price": "612.345000000000000000",
      "fetchedAt": "2026-09-30T12:00:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 135,
  "hasNext": true
}
```

### 4. Trend for a period

```http
GET /api/v1/prices/trend?from=2026-09-01T00:00:00Z&to=2026-09-30T23:59:59Z
```

The trend is determined by comparing the earliest and latest prices in the period:

- `UPWARD` — the latest price is greater than the earliest
- `DOWNWARD` — the latest price is lower than the earliest
- `FLAT` — the prices are equal

`start_date` and `end_date` are the UTC dates of the earliest and latest records inside the requested period
(`from`/`to`), not the period boundaries themselves.

Response:

```json
{
  "symbol": "BNBUSDT",
  "start_date": "2026-09-01",
  "end_date": "2026-09-30",
  "trend": "UPWARD"
}
```

If the period contains no data or fewer than two records (for example, only one record), the API returns
`404 Not Found` with an error description.

## Configuration and resilience

### `BinanceClientConfig`

Declares the `RestClient binanceRestClient` bean:

- `JdkClientHttpRequestFactory` over `java.net.http.HttpClient` with `connectTimeout` and `readTimeout` from
  `binance.client.*`, so a hung request does not block the scheduler thread;
- HTTP/1.1 is forced (no HTTP/2 upgrade is needed);
- `baseUrl` is taken directly from `binance.base-url` (`BINANCE_BASE_URL`);
- `BinanceRateLimitInterceptor` is attached: before every request it calls `BinanceRateLimiter#acquire()`, and after
  any response (including `4xx`/`5xx`/`429`/`418`) it passes the response headers and status to
  `BinanceRateLimiter#onResponse(...)` before `RestClient` processes the status.

`BinanceClient` uses this `RestClient` and `RetryOperations` to call:

- `GET /api/v3/avgPrice?symbol={symbol}` — the response must contain a positive `BigDecimal` price; missing, null,
  non-numeric or non-positive (`<= 0`) values are rejected with `BinanceClientException`;
- `GET /api/v3/exchangeInfo?symbol={symbol}&showPermissionSets=false` — the response is reduced to one symbol and
  excludes permission sets.

An empty response body produces `BinanceClientException("Binance returned an empty response")`. Payload conversion
errors are translated to `BinanceClientException("Binance response contains an invalid payload")`, while a domain
validation error raised by `BinanceAvgPriceResponse` is preserved via `NestedExceptionUtils.getMostSpecificCause(...)`.

### `AppConfig`

Infrastructure beans not tied to a specific integration:

- `Clock` — `Clock.systemUTC()`, the single time source for `fetchedAt`;
- `Sleeper` — Spring Retry `org.springframework.retry.backoff.Sleeper` (`Thread::sleep`), used by the backoff policy and
  the rate limiter for waiting.

The price scheduler uses `@Scheduled(fixedDelayString = "${binance.poll-interval}")`; Spring parses the ISO-8601
duration from `binance.poll-interval` (`application.yaml`: `${BINANCE_POLL_INTERVAL:PT30S}`).

### Binance rate limits and retries

#### Dynamic limits and shared limiter

- `BinanceLimitsService` periodically (`@Scheduled(fixedDelayString = "${binance.client.limits-refresh-interval:PT3H}")`)
  requests `GET /api/v3/exchangeInfo?symbol={symbol}&showPermissionSets=false` via
  `BinanceClient#fetchExchangeInfo(properties.symbol())`. The first load runs immediately after startup in a background
  scheduler thread and does not block context startup. Limit loading can be disabled with
  `binance.client.limits-refresh-enabled=false`;
- `BinanceExchangeInfoResponse#findRequestWeightPerMinuteLimit()` returns the first positive `limit` for
  `rateLimitType = "REQUEST_WEIGHT"` and `interval = "MINUTE"` (for example, `6000`); the value is passed to
  `BinanceRateLimiter#configureLimit(long)`. The used-weight header `X-MBX-USED-WEIGHT-1M` is a constant in
  `BinanceRateLimiter` and the limit is not hardcoded. On load failure (`BinanceClientException`/`RestClientException` —
  `WARN` without stacktrace, other errors — `ERROR` with stacktrace) or when no matching entry exists (`WARN`), the
  previous limit is kept;
- `BinanceRateLimiter` is a single thread-safe singleton for all application threads (state protected by
  `ReentrantLock`). On every response (including errors) it updates used weight from `X-MBX-USED-WEIGHT-1M`, keeping
  the maximum within the minute so a late response cannot reduce the counter. The `Date` header is used only to
  determine the response minute (UTC): if the response minute is earlier than the current known minute, the response is
  considered stale and its used weight is ignored. The counter resets at the start of each calendar minute according to
  `clock.instant()` (UTC, forward only);
- safety buffer: if `usedWeight >= ceilDiv(limit * weightSafetyPercent, 100)` (`binance.client.weight-safety-percent`,
  range `1..100`, recommended `85–90`, default `90`), new requests wait until the start of the next calendar minute.
  Waiting happens before sending the request in `BinanceRateLimiter#acquire()`, outside the lock (sleep is outside
  `ReentrantLock`), and the condition is rechecked after waking up;
- on `429`/`418` responses the limiter immediately sets a global pause for all threads: it reads `Retry-After` in
  seconds (non-negative value only, the full value is used without capping; if the header is missing or invalid, it
  falls back to the start of the next calendar minute) and blocks requests for `Retry-After + 500 ms`. Pauses and their
  durations are calculated from `clock.instant()`. On extreme `Instant` overflow the pause saturates at `Instant.MAX`.
  The pause does not stop the scheduler: the next request, including from the next tick, waits in `acquire()` until the
  pause ends.

#### Retries

Retries are implemented with Spring Retry: `BinanceRetryConfig` creates a `RetryTemplate` bean injected into
`BinanceClient` as `RetryOperations`:

- number of attempts — `binance.client.max-attempts` (default `3`; values `< 1` are rejected by configuration
  validation at startup);
- only network errors/timeouts (`ResourceAccessException`) and `5xx` (`RestClientResponseException` with
  `is5xxServerError`) are retried; `4xx` (`400`/`401`/`403`/`404`/`451`), `429` and `418` are not retried;
- retry delay — standard `ExponentialBackOffPolicy`: initial interval `binance.client.retry-backoff` (`PT0.5S`),
  default multiplier `2.0`, maximum interval `binance.client.max-retry-backoff` (`PT10S`), waiting through Spring
  Retry `Sleeper`;
- after attempts are exhausted, the last exception (`RestClientException`) is caught by the scheduler and logged at
  `WARN` without a stacktrace: the scheduler keeps running and no database record is created.
  `BinanceClientException` for an invalid payload (including a non-positive price or empty response) is raised after
  the HTTP response and is not retried.

## Error handling

- A Binance request failure (network, timeout, `4xx`, `429`, `5xx`) is logged at `WARN` and does not stop the
  scheduler; unexpected exceptions are logged at `ERROR` with a stacktrace. An invalid Binance response (including a
  deserialization error, an empty response and a non-positive price) produces `BinanceClientException`, which is
  logged at `WARN`. A failed Binance request never triggers a save: a database record is created only after a valid
  price is received.
- The HTTP client has explicit timeouts; the global limiter tracks `X-MBX-USED-WEIGHT-1M` and the safety buffer, and
  on `429`/`418` holds a global `Retry-After + 500 ms` pause (full `Retry-After` value without capping, fallback to
  the start of the next calendar minute + 500 ms); only network errors and `5xx` are retried.
- Request validation errors return `400 Bad Request`.
- HTTP-level errors (for example, unknown path `404` or unsupported method `405`) are returned as `ProblemDetail`.

## Tests

- Unit tests for `PriceService` (JUnit 5, Mockito): average calculation and rounding (`HALF_UP`, scale 8), empty
  period and `from > to`, trend `UPWARD`/`DOWNWARD`/`FLAT` and insufficient records, pagination and its metadata,
  invalid parameters, latest record and missing data, `fetchedAt` truncation and transaction annotations.
- Unit tests for `BinanceClient` (JUnit 5, `MockRestServiceServer`): deserialization/validation of
  `BinanceAvgPriceResponse` (JSON string -> `BigDecimal`, rejecting `null`/`0`/negative prices), `fetchAvgPrice`,
  empty response handling, `fetchExchangeInfo` query parameters (`symbol` and `showPermissionSets=false`) and
  `findRequestWeightPerMinuteLimit()`.
- Unit tests for `BinancePriceScheduler`: a successful poll saves a record; a Binance error does not save and does not
  break the scheduler.
- Unit tests for `BinanceLimitsService`: a valid limit configures the rate limiter; a missing limit or a Binance error
  keeps the previous limit.
- Integration tests for `PriceApiIntegrationTest` (Testcontainers PostgreSQL 17 + WireMock): the database is seeded
  from the SQL fixture `src/test/resources/sql/prices-test-data.sql`; all REST endpoints are verified — `/latest`
  (including Binance polling through WireMock and `BinancePriceScheduler`), `/average`, `/prices`, `/trend`.
- Mockito is attached as a Java agent in the Gradle `test` task, so it does not self-attach dynamically.

Run the tests (Docker is required for the integration tests; without Docker they are skipped):

```bash
./gradlew test
```

## Database structure

Table `prices`:

| Column       | Type             | Description                                     |
|--------------|------------------|-------------------------------------------------|
| `id`         | `BIGSERIAL`      | Primary key                                     |
| `symbol`     | `VARCHAR(32)`    | Trading pair symbol                             |
| `price`      | `NUMERIC(38,18)` | Average price (18 decimal places of precision)  |
| `fetched_at` | `TIMESTAMPTZ`    | Time the price was fetched from Binance (UTC)   |

Index: one composite index `idx_prices_symbol_fetched_at (symbol, fetched_at, id)` for symbol lookups ordered by
`fetched_at` and `id`.

The schema is created and versioned by Liquibase (`src/main/resources/db/changelog`): the single changeset
`001-create-prices-table` creates the `prices` table, the `price NUMERIC(38,18)` column and the composite index
`(symbol, fetched_at, id)`.
