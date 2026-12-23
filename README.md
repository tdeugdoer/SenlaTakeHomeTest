# SenlaTakeHomeTest — сервис сбора и анализа средней цены Binance

Сервис по расписанию запрашивает среднюю цену торговой пары на Binance
(`https://api.binance.com/api/v3/avgPrice`), сохраняет полученные значения в
PostgreSQL и предоставляет доступ к ним через REST API.

## Стек

- Java 25
- Spring Boot (Core, MVC, Data JPA, Validation, Scheduling)
- Spring HTTP Interface (`@ImportHttpServices`, `@HttpExchange`)
- Spring Retry (`RetryTemplate`, `BackOffPolicy`, `Sleeper`)
- PostgreSQL
- Liquibase
- Lombok (`@Slf4j`, `@RequiredArgsConstructor`, `@Getter`)
- MapStruct (маппинг сущностей в DTO)
- springdoc-openapi (Swagger UI, OpenAPI 3)
- JUnit 5, Mockito, Testcontainers, WireMock
- Docker, Docker Compose
- Gradle, Git

## Архитектура

- `controller` — REST-контроллеры, валидация входных параметров, обработка ошибок (`ProblemDetail`)
- `service` — бизнес-логика: среднее значение, пагинация, тренд
- `mapper` — MapStruct-маппер `PriceMapper` (сущность `Price` → DTO)
- `client` — HTTP-интерфейс Binance (`BinanceApiClient` с `@HttpExchange`), клиент `BinanceClient` (таймауты, классификация ошибок, ретраи через `RetryOperations`) и `BinanceBackOffPolicy`
- `config` — свойства (`BinanceProperties`), HTTP-клиент Binance (`BinanceClientConfig`), ретраи (`BinanceRetryConfig`), общие бины (`AppConfig`), OpenAPI (`OpenApiConfig`)
- `scheduler` — периодический опрос Binance (`@Scheduled`)
- `repository` — доступ к данным (Spring Data JPA); агрегаты считаются запросами `sum` и `count` без проекций
- `entity` / `dto` — сущности БД и модели ответов API

Цена хранится в `BigDecimal`, время получения — в `Instant` (UTC).
Read-only запросы (`latest`, `average`, `prices`, `trend`) выполняются в
транзакции с изоляцией `REPEATABLE_READ`, поэтому несколько запросов внутри
одного метода (например, `count` + `sum` или content + count страницы) читают
согласованный снимок данных.
Логирование ведётся через SLF4J с Lombok `@Slf4j`. Ожидаемые сбои обращения к
Binance логируются на уровне `WARN` без стектрейса, неожиданные ошибки — на
уровне `ERROR` со стектрейсом.
`BINANCE_POLL_INTERVAL` валидируется при старте: значение должно быть
положительным `Duration` не меньше 1 мс (`PT0S`, отрицательные и слишком малые
значения отклоняются с `IllegalArgumentException`).

## Запуск

### Требования

- Docker и Docker Compose

### Быстрый старт

```bash
docker compose up --build
```

Сервис будет доступен по адресу `http://localhost:8080`.

После запуска сервис начинает периодически опрашивать Binance и сохранять
записи в БД. Первые данные появятся после первого успешного опроса.

PostgreSQL из `docker-compose.yml` доступен только на localhost
(`127.0.0.1:5432`), снаружи контейнерной сети порт не публикуется.

### Локальный запуск без Docker

1. Поднять PostgreSQL (например, `docker compose up -d postgres`).
2. Указать переменные окружения подключения к БД (см. ниже).
3. Выполнить:

```bash
./gradlew bootRun
```

## Переменные окружения

| Переменная | Описание | Значение по умолчанию |
|---|---|---|
| `BINANCE_POLL_INTERVAL` | Интервал опроса Binance в формате ISO-8601 (`Duration`), должен быть положительным и не меньше 1 мс, например `PT30S` | `PT30S` |
| `BINANCE_SYMBOL` | Торговая пара для опроса | `BNBUSDT` |
| `BINANCE_BASE_URL` | Базовый URL API Binance, должен быть абсолютным http/https URL | `https://api.binance.com` |
| `DB_URL` | JDBC URL PostgreSQL | `jdbc:postgresql://localhost:5432/senla` |
| `DB_USERNAME` | Пользователь БД | `senla` |
| `DB_PASSWORD` | Пароль БД | `senla` (локальный dev-дефолт; в реальном окружении задаётся только через переменную окружения) |
| `SERVER_PORT` | Порт HTTP-сервера | `8080` |

Значения по умолчанию в таблице — локальные dev-дефолты. В репозитории
остаётся только явно помеченный локальный dev-дефолт `senla` (для
`application.yaml` и `docker-compose.yml`); в реальных окружениях `DB_PASSWORD`
(как и остальные параметры подключения) задаётся только через переменную
окружения и при необходимости переопределяется.

## REST API

Все даты передаются в формате ISO-8601 в UTC, например
`2026-09-01T00:00:00Z`. Интервал `[from, to]` включает обе границы.
Если `from` позже `to`, возвращается `400 Bad Request`.
Цены в ответах передаются как строки в plain-формате (без научной нотации):
в DTO используется `@JsonFormat(shape = JsonFormat.Shape.STRING)`, а глобальная
настройка `spring.jackson.write.write-bigdecimal-as-plain: true` в
`application.yaml` гарантирует plain-представление без научной нотации
(кастомный сериализатор не требуется).
Если данных для `latest`, `average` или `trend` нет, возвращается `404 Not Found`.

### 1. Последняя сохранённая запись

```http
GET /api/v1/prices/latest
```

Ответ:

```json
{
  "symbol": "BNBUSDT",
  "price": "612.34500000",
  "fetchedAt": "2026-09-30T12:00:00Z"
}
```

### 2. Средняя цена за период

```http
GET /api/v1/prices/average?from=2026-09-01T00:00:00Z&to=2026-09-30T23:59:59Z
```

Ответ:

```json
{
  "averagePrice": "610.12345679"
}
```

### 3. Записи за период с пагинацией

```http
GET /api/v1/prices?from=2026-09-01T00:00:00Z&to=2026-09-30T23:59:59Z&page=0&size=20
```

Параметры:

- `page` — номер страницы, начиная с `0` (`>= 0`, по умолчанию `0`)
- `size` — размер страницы от `1` до `100` (по умолчанию `20`)

Некорректные `page`/`size` (в том числе выход за допустимый диапазон или
переполнение `page * size`) приводят к `400 Bad Request`.
Если за период нет записей, возвращается `200 OK` с пустым массивом `items`
и `totalElements = 0`.

Записи отсортированы по времени получения по убыванию.

Ответ:

```json
{
  "items": [
    {
      "symbol": "BNBUSDT",
      "price": "612.34500000",
      "fetchedAt": "2026-09-30T12:00:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 135,
  "hasNext": true
}
```

### 4. Тренд за период

```http
GET /api/v1/prices/trend?from=2026-09-01T00:00:00Z&to=2026-09-30T23:59:59Z
```

Тренд определяется сравнением самой ранней и самой поздней цены в интервале:

- `UPWARD` — последняя цена выше первой
- `DOWNWARD` — последняя цена ниже первой
- `FLAT` — цены равны

`start_date` и `end_date` — это UTC-даты самой ранней и самой поздней записи
внутри запрошенного интервала (`from`/`to`), а не границы самого интервала.

Ответ:

```json
{
  "symbol": "BNBUSDT",
  "start_date": "2026-09-01",
  "end_date": "2026-09-30",
  "trend": "UPWARD"
}
```

Если в интервале нет данных или записей недостаточно для расчёта (например,
всего одна запись), возвращается `404 Not Found` с описанием ошибки.

## Документация API (Swagger UI)

После запуска сервиса доступны:

- Swagger UI: `http://localhost:8080/swagger-ui.html` (редирект) и
  `http://localhost:8080/swagger-ui/index.html`
- OpenAPI-спецификация (JSON): `http://localhost:8080/v3/api-docs`

Спецификация генерируется springdoc-openapi: `OpenApiConfig` задаёт метаданные
OpenAPI (название, версию, описание), пути springdoc настроены в
`application.yaml`, а описания эндпоинтов, параметров и ответов (включая ошибки
в формате `application/problem+json`) добавляются программно через
`OpenApiCustomizer` в `OpenApiConfig`; контроллер `PriceController` содержит
только Spring MVC-аннотации и код методов.

## Конфигурация и отказоустойчивость

### `BinanceClientConfig`

Регистрирует HTTP-интерфейс Binance через `@ImportHttpServices(group = "binance", types = BinanceApiClient.class)`;
`BinanceApiClient` объявляет `GET /api/v3/avgPrice` аннотациями `@HttpExchange`/`@GetExchange`.
Бин `RestClientHttpServiceGroupConfigurer` для группы `binance` настраивает `RestClient.Builder`
через общий helper `configureRestClient(builder, properties)`:

- `JdkClientHttpRequestFactory` поверх `java.net.http.HttpClient` с `connectTimeout`
  и `readTimeout` из `binance.client.*` — зависший запрос не блокирует поток
  планировщика;
- принудительный HTTP/1.1 (не требуется HTTP/2-апгрейд);
- `baseUrl` нормализуется через `StringUtils.trimTrailingCharacter(baseUrl.trim(), '/')`
  (убираются завершающие `/`), поэтому путь `/api/v3/avgPrice` корректно склеивается
  с `BINANCE_BASE_URL`, в том числе с URL WireMock в тестах.

Helper `buildRestClient(properties)` собирает standalone `RestClient` с теми же
настройками для тестов, которым не нужен Spring-контекст.

### `AppConfig`

Инфраструктурные бины, не привязанные к конкретной интеграции:

- `Clock` — `Clock.systemUTC()`, единый источник времени для `fetchedAt`;
  в тестах подменяется фиксированным `Clock`;
- `Sleeper` — бин Spring Retry `org.springframework.retry.backoff.Sleeper`
  (`Thread::sleep`), чтобы backoff-политика тестировалась без реальных задержек;
- `binancePollInterval` — `Duration` из `BinanceProperties.pollInterval()`.
  Планировщик использует `@Scheduled(fixedDelayString = "#{@binancePollInterval.toMillis()}")`,
  то есть значение берётся из уже внедрённых типизированных properties, а не из
  повторно указанного ключа свойства в аннотации. Формат `BINANCE_POLL_INTERVAL`
  по-прежнему ISO-8601 (`PT30S`), поддержка обеспечивается биндингом `Duration`.

### Ретраи

Ретраи реализованы через Spring Retry: `BinanceRetryConfig` создаёт бин
`RetryTemplate`, который внедряется в `BinanceClient` как `RetryOperations`:

- число попыток — `binance.client.max-attempts` (по умолчанию 3,
  нормализуется к минимуму 1);
- повторяются только временные ошибки: сеть/таймаут
  (`ResourceAccessException`), `429 Too Many Requests` и `5xx`;
  `4xx` (кроме 429), пустой или некорректный ответ не повторяются
  (`retryOn` проверяет `BinanceClientException#isRetryable`);
- задержка перед повтором рассчитывается `BinanceBackOffPolicy`: экспоненциальный
  backoff от `binance.client.retry-backoff` (`PT0.5S`, `PT1S`, ...), ограниченный
  `binance.client.max-retry-backoff` (`PT10S`); отрицательный/нулевой
  `retry-backoff` даёт нулевую задержку, `max-retry-backoff` `null`/отрицательный —
  без ограничения, `PT0S` — нулевую задержку; при переполнении без cap
  используется максимально представимое `Duration`;
- для `429` приоритет у заголовка `Retry-After` (секунды или HTTP-date),
  значение ограничивается `binance.client.max-retry-after` (`PT10S`);
- ожидание выполняется через Spring Retry `Sleeper`; при `InterruptedException`
  восстанавливается флаг прерывания потока, а ошибка оборачивается в
  неретраибельный `BinanceClientException`;
- после исчерпания попыток последнее `BinanceClientException` логируется в
  `BinanceClient` на `WARN` без стектрейса и перехватывается планировщиком:
  планировщик не останавливается, запись в БД не создаётся (в `RetryTemplate`
  дополнительно оставлен defensive-флаг `setThrowLastExceptionOnExhausted(true)`).

Circuit breaker в сервисе **не используется**: при одном опросе в 30 секунд и
трёх попытках с ограниченным backoff отдельный размыкатель не даёт выигрыша, а
планировщик и так изолирует сбои Binance (ошибка не роняет поток и не влияет на
REST API). При необходимости его можно добавить декларативно, без ручного кода:

- **Resilience4j** (starter для соответствующей версии Spring Boot +
  `spring-boot-starter-aop`): аннотации
  `@CircuitBreaker(name = "binance")`, `@Retry(name = "binance")`,
  `@RateLimiter` на методе клиента; параметры (`slidingWindowSize`,
  `failureRateThreshold`, `waitDurationInOpenState`, `maxAttempts`,
  `waitDuration`) задаются в `application.yaml`, fallback — через `@Recover`
  или `fallbackMethod`;
- **Spring Cloud Circuit Breaker** (абстракция над Resilience4j) — для
  программного или конфигурационного подключения размыкателя.

В текущей реализации для ретраев используется программный `RetryTemplate` из
Spring Retry с кастомной `BinanceBackOffPolicy`: он не требует AOP-прокси и
`@EnableRetry`, позволяет учитывать `Retry-After` и легко проверяется unit- и
интеграционными тестами (WireMock + подменяемый `Sleeper`).

## Обработка ошибок

- Ошибка обращения к Binance (сеть, таймаут, `429 Too Many Requests`,
  `5xx`) логируется и не останавливает планировщик.
- Для HTTP-клиента заданы таймауты; при `429` учитывается заголовок
  `Retry-After`; для временных сбоев предусмотрен ограниченный retry.
- Запись в БД выполняется только после успешного ответа Binance: в рамках
  одного успешного опроса создаётся не более одной записи; ошибки и ретраи не
  приводят к дублированию или частичной записи. Повторный успешный опрос
  создаёт новую запись с новым `fetchedAt`.
- Ошибки валидации запросов возвращаются с кодом `400 Bad Request`.
- Ошибки HTTP-уровня возвращаются в формате `ProblemDetail`: неизвестный
  путь — `404`, неподдерживаемый метод — `405`, неподдерживаемый
  `Content-Type` — `415`. Исключение — `406 Not Acceptable`: он возвращается
  без тела, так как клиент не принимает `application/problem+json`.

## Тесты

- Unit-тесты (JUnit 5, Mockito) — бизнес-логика: средняя цена, тренд, пагинация,
  маппинг MapStruct, планировщик, клиент Binance и `BinanceBackOffPolicy`/`RetryTemplate`,
  разбор `Retry-After`.
- Интеграционные тесты (Testcontainers, WireMock) — контроллеры, JPA, Liquibase,
  взаимодействие с Binance, OpenAPI/Swagger UI. Они используют Testcontainers
  и при отсутствии Docker пропускаются (`disabledWithoutDocker = true`),
  поэтому для полного прогона нужен запущенный Docker.

Запуск:

```bash
./gradlew test
```

## Структура БД

Таблица `prices`:

| Колонка | Тип | Описание |
|---|---|---|
| `id` | `BIGSERIAL` | Первичный ключ |
| `symbol` | `VARCHAR` | Символ торговой пары |
| `price` | `NUMERIC` | Средняя цена |
| `fetched_at` | `TIMESTAMPTZ` | Время получения данных от Binance (UTC) |

Индексы: `(symbol, fetched_at)` и `fetched_at`.

Схема создаётся и версионируется миграциями Liquibase
(`src/main/resources/db/changelog`).
