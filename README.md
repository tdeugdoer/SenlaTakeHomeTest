# SenlaTakeHomeTest — сервис сбора и анализа средней цены Binance

Сервис по расписанию запрашивает среднюю цену торговой пары на Binance
(`https://api.binance.com/api/v3/avgPrice`), сохраняет полученные значения в
PostgreSQL и предоставляет доступ к ним через REST API.

## Стек

- Java 17+ (в проекте используется Java 25)
- Spring Boot (Core, MVC, Data JPA, Validation, Scheduling)
- PostgreSQL
- Liquibase
- JUnit 5, Mockito, Testcontainers, WireMock
- Docker, Docker Compose
- Gradle, Git

## Архитектура

- `controller` — REST-контроллеры и валидация входных параметров
- `service` — бизнес-логика: среднее значение, пагинация, тренд
- `client` — HTTP-клиент для Binance (`/api/v3/avgPrice`)
- `scheduler` — периодический опрос Binance (`@Scheduled`)
- `repository` — доступ к данным (Spring Data JPA)
- `entity` / `dto` — сущности БД и модели ответов API

Цена хранится в `BigDecimal`, время получения — в `Instant` (UTC).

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
| `BINANCE_POLL_INTERVAL` | Интервал опроса Binance в формате ISO-8601 (`Duration`), например `PT30S` | `PT30S` |
| `BINANCE_SYMBOL` | Торговая пара для опроса | `BNBUSDT` |
| `BINANCE_BASE_URL` | Базовый URL API Binance | `https://api.binance.com` |
| `DB_URL` | JDBC URL PostgreSQL | `jdbc:postgresql://localhost:5432/senla` |
| `DB_USERNAME` | Пользователь БД | `senla` |
| `DB_PASSWORD` | Пароль БД | `senla` |
| `SERVER_PORT` | Порт HTTP-сервера | `8080` |

## REST API

Все даты передаются в формате ISO-8601 в UTC, например
`2026-09-01T00:00:00Z`. Интервал `[from, to]` включает обе границы.
Если `from` позже `to`, возвращается `400 Bad Request`.
Цены в ответах передаются как строки в plain-формате (без научной нотации).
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
  "averagePrice": "610.12345678"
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

## Обработка ошибок

- Ошибка обращения к Binance (сеть, таймаут, `429 Too Many Requests`,
  `5xx`) логируется и не останавливает планировщик.
- Для HTTP-клиента заданы таймауты; при `429` учитывается заголовок
  `Retry-After`; для временных сбоев предусмотрен ограниченный retry.
- Запись в БД выполняется только после успешного ответа Binance; повторный
  опрос создаёт новую запись с новым `fetchedAt`, дублирование одного и того же
  ответа исключено.
- Ошибки валидации запросов возвращаются с кодом `400 Bad Request`.
- Ошибки HTTP-уровня также возвращаются в формате `ProblemDetail`:
  неизвестный путь — `404`, неподдерживаемый метод — `405`,
  неподдерживаемый `Content-Type` — `415`, неприемлемый `Accept` — `406`.

## Тесты

- Unit-тесты (JUnit 5, Mockito) — бизнес-логика: средняя цена, тренд, пагинация.
- Интеграционные тесты (Testcontainers, WireMock) — контроллеры, JPA, Liquibase,
  взаимодействие с Binance.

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
