# SenlaTakeHomeTest — сервис сбора и анализа средней цены Binance

Сервис по расписанию запрашивает среднюю цену торговой пары на Binance (`https://api.binance.com/api/v3/avgPrice`),
сохраняет полученные значения в
PostgreSQL и предоставляет доступ к ним через REST API.

## Стек

- Java 21
- Spring Boot 3.5 (Core, Spring MVC `RestClient`, Data JPA, Validation, Scheduling)
- Spring Retry (`RetryTemplate`, `ExponentialBackOffPolicy`, `Sleeper`)
- PostgreSQL
- Liquibase
- Lombok (`@Slf4j`, `@RequiredArgsConstructor`, `@Getter`)
- JUnit 5, Mockito, Testcontainers, WireMock
- Docker, Docker Compose
- Gradle, Git

## Архитектура

- `controller` — REST-контроллеры, валидация входных параметров, обработка ошибок (`ProblemDetail`)
- `service` — бизнес-логика: среднее значение, пагинация, тренд
- `client` — HTTP-клиент Binance: бин `RestClient binanceRestClient` (собран в `BinanceClientConfig`), `BinanceClient`
  (вызовы `/api/v3/avgPrice` и `/api/v3/exchangeInfo` через `RetryOperations`), глобальный лимитер `BinanceRateLimiter`
  и HTTP-интерцептор `BinanceRateLimitInterceptor`
- `config` — свойства (`BinanceProperties`), HTTP-клиент Binance (`BinanceClientConfig`), ретраи (`BinanceRetryConfig`),
  общие бины (`AppConfig`)
- `scheduler` — периодический опрос Binance (`@Scheduled`) и загрузка лимитов (`BinanceLimitsService`)
- `util` — утилиты (`BinanceRateLimitUtils`)
- `repository` — доступ к данным (Spring Data JPA); средняя цена считается одним агрегатным запросом `count` + `sum` с
  проекцией `PriceRepository.PriceAggregate`
- `entity` / `dto` — сущности БД и модели ответов API (маппинг `Price` → DTO выполняется статическими фабриками
  `PriceResponse.from` / `PricePageResponse.from`)

Цена хранится в `BigDecimal`, время получения — в `Instant` (UTC).
Read-only запросы `latest` и `average` выполняются в обычной read-only транзакции (один SQL-запрос); запросы `prices` и
`trend`, которым нужны согласованные данные
из двух запросов (content + count страницы, самая ранняя и самая поздняя запись),
выполняются в read-only транзакции с изоляцией `REPEATABLE_READ`.
Логирование ведётся через SLF4J с Lombok `@Slf4j`. Ожидаемые сбои обращения к
Binance логируются на уровне `WARN` без стектрейса, неожиданные ошибки — на
уровне `ERROR` со стектрейсом.

Конфигурация (`BinanceProperties`) валидируется при старте средствами Bean
Validation (`@Validated` + `@NotNull`/`@NotBlank`/`@Size`/`@Min`/`@Max`/`@DurationMin`
и `@AssertTrue`-проверки URL и соотношения backoff-интервалов): некорректные
значения приводят к ошибке привязки свойств на старте приложения.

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

PostgreSQL из `docker-compose.yml` публикует порт только на localhost (`127.0.0.1:5432`).

### Локальный запуск без Docker

1. Поднять PostgreSQL (например, `docker compose up -d postgres`).
2. Указать переменные окружения подключения к БД (см. ниже).
3. Выполнить:

```bash
./gradlew bootRun
```

## Переменные окружения

| Переменная                               | Описание                                                                                              | Значение по умолчанию                    |
|------------------------------------------|-------------------------------------------------------------------------------------------------------|------------------------------------------|
| `BINANCE_POLL_INTERVAL`                  | Интервал опроса Binance в формате ISO-8601 (`Duration`), должен быть не меньше 1 мс, например `PT30S` | `PT30S`                                  |
| `BINANCE_SYMBOL`                         | Торговая пара для опроса (до 32 символов)                                                             | `BNBUSDT`                                |
| `BINANCE_BASE_URL`                       | Базовый URL API Binance, должен быть абсолютным http/https URL                                        | `https://api.binance.com`                |
| `BINANCE_SCHEDULER_ENABLED`              | Включён ли периодический опрос Binance (`@Scheduled`)                                                 | `true`                                   |
| `DB_URL`                                 | JDBC URL PostgreSQL                                                                                   | `jdbc:postgresql://localhost:5432/senla` |
| `DB_USERNAME`                            | Пользователь БД                                                                                       | `senla`                                  |
| `DB_PASSWORD`                            | Пароль БД                                                                                             | `senla`                                  |
| `SERVER_PORT`                            | Порт HTTP-сервера                                                                                     | `8080`                                   |
| `BINANCE_CLIENT_CONNECT_TIMEOUT`         | Таймаут установки соединения с Binance (ISO-8601 `Duration`, не меньше 1 мс)                          | `PT3S`                                   |
| `BINANCE_CLIENT_READ_TIMEOUT`            | Таймаут чтения ответа Binance (ISO-8601 `Duration`, не меньше 1 мс)                                   | `PT5S`                                   |
| `BINANCE_CLIENT_MAX_ATTEMPTS`            | Максимальное число попыток запроса к Binance (`>= 1`)                                                 | `3`                                      |
| `BINANCE_CLIENT_RETRY_BACKOFF`           | Начальная задержка перед повтором (ISO-8601 `Duration`, не меньше 1 мс)                               | `PT0.5S`                                 |
| `BINANCE_CLIENT_MAX_RETRY_BACKOFF`       | Максимальная задержка перед повтором (не меньше `retry-backoff`)                                      | `PT10S`                                  |
| `BINANCE_CLIENT_LIMITS_REFRESH_INTERVAL` | Интервал обновления лимитов Binance (ISO-8601 `Duration`, не меньше 1 мс)                             | `PT3H`                                   |
| `BINANCE_CLIENT_LIMITS_REFRESH_ENABLED`  | Включена ли загрузка лимитов из `exchangeInfo`                                                        | `true`                                   |
| `BINANCE_CLIENT_WEIGHT_SAFETY_PERCENT`   | Порог used weight в процентах от лимита (`1..100`)                                                    | `90`                                     |

Клиентские настройки Binance (`BINANCE_CLIENT_*`) переопределяют значения из
`application.yaml` через relaxed binding Spring Boot; в `application.yaml`
заданы перечисленные выше значения по умолчанию.

## REST API

Все даты передаются в формате ISO-8601 в UTC, например
`2026-09-01T00:00:00Z`. Интервал `[from, to]` включает обе границы.
Если `from` позже `to`, возвращается `400 Bad Request`.

`fetchedAt` записывается в UTC с точностью до секунд (`YYYY-MM-DDTHH:mm:ssZ`): при сохранении `Instant.now(clock)`
усекается до
секунд.

Средняя цена в `average` — числовое поле JSON без кавычек и без научной
нотации: `BigDecimal` с масштабом 8 сериализуется Jackson как JSON-число, а
`spring.jackson.generator.write-bigdecimal-as-plain: true` в `application.yaml`
гарантирует plain-представление без экспоненты.
Цена в `latest` и `items` передаётся строкой в plain-десятичном формате (`BigDecimal.toPlainString()`, без экспоненты),
поскольку в БД она хранится в
`NUMERIC(38,18)` и возвращается с 18 знаками после запятой.

Если данных для `latest`, `average` или `trend` нет, возвращается `404 Not Found`.

### 1. Последняя сохранённая запись

```http
GET /api/v1/prices/latest
```

Ответ:

```json
{
  "symbol": "BNBUSDT",
  "price": "612.345000000000000000",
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
  "averagePrice": 610.12345679
}
```

`averagePrice` — арифметическое среднее сохранённых цен за период с масштабом
8 и округлением `HALF_UP`.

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

## Конфигурация и отказоустойчивость

### `BinanceClientConfig`

Объявляет бин `RestClient binanceRestClient`:

- `JdkClientHttpRequestFactory` поверх `java.net.http.HttpClient` с `connectTimeout`
  и `readTimeout` из `binance.client.*` — зависший запрос не блокирует поток
  планировщика;
- принудительный HTTP/1.1 (не требуется HTTP/2-апгрейд);
- `baseUrl` берётся напрямую из `binance.base-url` (`BINANCE_BASE_URL`);
- подключается `BinanceRateLimitInterceptor`: перед каждым запросом вызывает
  `BinanceRateLimiter#acquire()`, а после получения любого ответа (включая
  ошибочные `4xx`/`5xx`/`429`/`418`) передаёт его заголовки и статус в
  `BinanceRateLimiter#onResponse(...)` до обработки статуса `RestClient`.

`BinanceClient` использует этот `RestClient` и `RetryOperations` для вызовов
`GET /api/v3/avgPrice?symbol=...` и `GET /api/v3/exchangeInfo`. Ответ
`avgPrice` должен содержать положительную цену: пустая, нечисловая или
неположительная (`<= 0`) цена отклоняется `BinanceClientException`.

### `AppConfig`

Инфраструктурные бины, не привязанные к конкретной интеграции:

- `Clock` — `Clock.systemUTC()`, единый источник времени для `fetchedAt`;
  в тестах подменяется фиксированным `Clock`;
- `Sleeper` — бин Spring Retry
  `org.springframework.retry.backoff.Sleeper` (`Thread::sleep`), используемый
  backoff-политикой и лимитером для ожиданий.

Планировщик использует `@Scheduled(fixedDelayString = "${binance.poll-interval}")`;
Spring парсит ISO-8601-длительность из свойства `binance.poll-interval`
(`application.yaml`: `${BINANCE_POLL_INTERVAL:PT30S}`).

### Лимиты Binance и ретраи

#### Динамические лимиты и общий лимитер

- `BinanceLimitsService` периодически (`@Scheduled` с `fixedDelay`, интервал
  `binance.client.limits-refresh-interval`, по умолчанию `PT3H`) запрашивает
  `GET /api/v3/exchangeInfo` через `BinanceClient#fetchExchangeInfo()`. Первая
  загрузка выполняется сразу после старта в фоновом потоке планировщика и не
  блокирует поднятие контекста. Загрузку/обновление лимитов можно отключить
  свойством `binance.client.limits-refresh-enabled=false`;
- из `rateLimits` выбирается запись с `rateLimitType = "REQUEST_WEIGHT"`,
  `interval = "MINUTE"` и положительным `limit` (например, `6000`); её
  `limit` передаётся в `BinanceRateLimiter#configureLimit(long)`. Заголовок
  used-weight `X-MBX-USED-WEIGHT-1M` хранится константой в
  `BinanceRateLimiter`. Лимит не хардкодится; при ошибке загрузки (`BinanceClientException`/`RestClientException` —
  `WARN` без стектрейса,
  прочие ошибки — `ERROR` со стектрейсом) или отсутствии подходящей записи (`WARN`) сохраняется предыдущее значение;
- `BinanceRateLimiter` — единый потокобезопасный singleton-лимитер для всех
  потоков приложения (состояние защищено `ReentrantLock`). На каждом ответе
  Binance (включая ошибки) обновляется used weight из заголовка
  `X-MBX-USED-WEIGHT-1M` (в пределах минуты берётся максимум, чтобы запоздалый
  ответ не уменьшил счётчик). Заголовок `Date` используется только для
  определения минуты ответа (UTC): если минута ответа раньше текущей известной
  минуты, ответ считается устаревшим и его used weight не применяется. Счётчик
  сбрасывается в начале каждой календарной минуты по времени `clock.instant()`
  (UTC, только при движении времени вперёд);
- safety buffer: если `usedWeight >= ceilDiv(limit * weightSafetyPercent, 100)`
  (`binance.client.weight-safety-percent`, допустимый диапазон `1..100`,
  рекомендуемое значение 85–90, по умолчанию `90`), новые запросы ожидают
  начала следующей календарной минуты. Ожидание выполняется до отправки запроса в
  `BinanceRateLimiter#acquire()`, вне блокировки (sleep вне `ReentrantLock`) и с
  перепроверкой после пробуждения;
- при ответах `429`/`418` лимитер немедленно выставляет глобальную паузу для
  всех потоков: читает `Retry-After` в секундах (только неотрицательное
  значение, используется полное значение без обрезки; при отсутствии/невалидном
  заголовке — fallback до начала следующей календарной минуты + 500 мс) и
  блокирует запросы на `Retry-After + 500 мс`. Время пауз и их длительности считаются от
  `clock.instant()`. При экстремальном переполнении `Instant` блокировка
  насыщается до `Instant.MAX`. Пауза не прерывает планировщик: следующий запрос (в том числе из следующего тика) сам
  ждёт окончания паузы в `acquire()`.

#### Ретраи

Ретраи реализованы через Spring Retry: `BinanceRetryConfig` создаёт бин
`RetryTemplate`, который внедряется в `BinanceClient` как `RetryOperations`:

- число попыток — `binance.client.max-attempts` (по умолчанию 3; значения < 1
  отклоняются валидацией конфигурации при старте);
- повторяются только сетевые ошибки/таймауты (`ResourceAccessException`) и
  `5xx` (`RestClientResponseException` с `is5xxServerError`); `4xx`
  (`400`/`401`/`403`/`404`/`451`), `429` и `418` не ретраятся;
- задержка перед повтором — стандартный `ExponentialBackOffPolicy`: начальный
  интервал `binance.client.retry-backoff` (`PT0.5S`), множитель `2.0`,
  максимальный интервал `binance.client.max-retry-backoff` (`PT10S`), ожидание
  через Spring Retry `Sleeper`;
- после исчерпания попыток последнее исключение (`RestClientException`)
  перехватывается планировщиком и логируется на `WARN` без стектрейса:
  планировщик не останавливается, запись в БД не создаётся.
  `BinanceClientException` за некорректный payload (в том числе неположительную
  цену) возникает в `BinanceClient` после успешного HTTP-ответа и не ретраится.

## Обработка ошибок

- Ошибка обращения к Binance (сеть, таймаут, `4xx`, `429`, `5xx`) логируется
  на `WARN` и не останавливает планировщик; неожиданные исключения логируются
  на `ERROR` со стектрейсом. Некорректный ответ Binance (включая ошибку
  десериализации и неположительную цену) приводит к `BinanceClientException`,
  которая логируется на `WARN`. Ошибка запроса к Binance не приводит к вызову
  сохранения: запись в БД создаётся только после успешного получения валидной
  цены.
- Для HTTP-клиента заданы таймауты; глобальный лимитер учитывает
  `X-MBX-USED-WEIGHT-1M` и safety buffer, а на `429`/`418` выдерживает
  глобальную паузу `Retry-After + 500 мс` (полное значение Retry-After без
  обрезки, fallback — до начала следующей календарной минуты + 500 мс);
  ретраятся только сетевые ошибки и `5xx`.
- Ошибки валидации запросов возвращаются с кодом `400 Bad Request`.
- Ошибки HTTP-уровня (например, неизвестный путь — `404`,
  неподдерживаемый метод — `405`) возвращаются в формате `ProblemDetail`.

## Тесты

- Unit-тесты `PriceService` (JUnit 5, Mockito): расчёт среднего и округление (`HALF_UP`, масштаб 8), пустой период и
  `from > to`, тренд
  `UPWARD`/`DOWNWARD`/`FLAT` и недостаток записей, пагинация и её метаданные,
  невалидные параметры, последняя запись и отсутствие данных.
- Unit-тесты `BinanceClient` (JUnit 5, `MockRestServiceServer`):
  десериализация/валидация `BinanceAvgPriceResponse` (JSON-строка ->
  `BigDecimal`, отклонение `null`/`0`/отрицательной цены) и `fetchAvgPrice`
  (успешный ответ, сохранение доменного сообщения об ошибке, оборачивание
  битого payload).
- Интеграционные тесты с Testcontainers PostgreSQL и WireMock: БД заполняется
  SQL-фикстурой (`src/test/resources/sql/prices-test-data.sql`), проверяются все
  REST-эндпоинты — `/latest` (включая опрос Binance через WireMock и
  `BinancePriceScheduler`), `/average`, `/prices`, `/trend`.
- Unit-тест планировщика: успешный опрос сохраняет запись, ошибка Binance не
  сохраняет запись и не роняет планировщик.

Запуск (для интеграционного теста нужен Docker):

```bash
./gradlew test
```

## Структура БД

Таблица `prices`:

| Колонка      | Тип              | Описание                                        |
|--------------|------------------|-------------------------------------------------|
| `id`         | `BIGSERIAL`      | Первичный ключ                                  |
| `symbol`     | `VARCHAR(32)`    | Символ торговой пары                            |
| `price`      | `NUMERIC(38,18)` | Средняя цена (точность 18 знаков после запятой) |
| `fetched_at` | `TIMESTAMPTZ`    | Время получения данных от Binance (UTC)         |

Индекс: один составной `idx_prices_symbol_fetched_at (symbol, fetched_at, id)`
для выборок по символу с сортировкой по `fetched_at` и `id`.

Схема создаётся и версионируется Liquibase (`src/main/resources/db/changelog`):
единственный changeset `001-create-prices-table` создаёт таблицу `prices`,
колонку `price NUMERIC(38,18)` и составной индекс `(symbol, fetched_at, id)`.
