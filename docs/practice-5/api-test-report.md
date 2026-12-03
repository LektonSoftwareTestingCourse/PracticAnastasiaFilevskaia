# API-тесты СМП — отчёт

Модуль: `services/api-tests` (Java 21, Maven, JUnit 5, REST-assured 5.4.0, Hamcrest, Awaitility 4.2.2, JSON Schema Validator).
Тесты сгруппированы по доменам: `gateway`, `cards`, `transactions`, `dashboard`, `simulator`, `internal`; билдеры тел, фабрики данных и спецификации запросов вынесены в `support`.

Источники ожиданий: `docs/api-spec.md` (далее — спецификация), `docs/api/openapi.yaml` (OpenAPI), контроллеры и обработчики ошибок сервисов (код), `services/gateway/src/main/resources/application.yml` (маршруты). Классы эквивалентности и границы бизнес-логики взяты из практики 2 (`docs/practice-2/test-design.md`, ветка `practice-5-filevskaia` основана на `main`; идентификаторы TC-AUTH-*, TC-CMS-* — оттуда).

---

## 1. Покрытие

### 1.1. Перечень эндпоинтов из трёх источников

| Эндпоинт | Спецификация | OpenAPI | Код | Маршрут Gateway |
|---|:-:|:-:|:-:|:-:|
| `GET /health` | ✓ | ✓ | ✓ (контроллер Gateway) | собственный |
| `POST /api/cards` | ✓ | ✓ | ✓ | `cards` |
| `GET /api/cards` | — | ✓ | ✓ | `cards` |
| `POST /api/cards/generate` | ✓ | ✓ | ✓ | `cards` |
| `GET /api/cards/{pan}` | ✓ | ✓ | ✓ | `cards` (+ кеш) |
| `PATCH /api/cards/{pan}` | — | ✓ | ✓ | `cards` |
| `DELETE /api/cards/{pan}` | — | ✓ | ✓ | `cards` |
| `POST /api/cards/{pan}/reserve` | — | ✓ (Internal) | ✓ | `cards` — открыт извне (D14) |
| `POST /api/cards/{pan}/rollback` | — | ✓ (Internal) | ✓ | `cards` — открыт извне (D14) |
| `POST /api/cards/bulk-update` | — | — | ✓ | `cards` |
| `POST /api/transactions` | ✓ | ✓ | ✓ (Switch `/api/internal/route`) | `switch` + RewritePath |
| `GET /api/transactions/search` | ✓ | ✓ | ✓ | `logger` |
| `GET /api/transactions/export` | — | ✓ | ✓ | `logger` |
| `POST /api/simulator/terminal/run` | ✓ | ✓ | ✓ | `terminal` |
| `POST /api/simulator/terminal/start`, `GET …/status` | — | ✓ | ✗ (в коде `start-continuous`, `stop`) | `terminal` |
| `POST /api/simulator/terminal/start-continuous`, `…/stop` | — | — | ✓ | `terminal` |
| `POST /api/simulator/merchant/run` | ✓ | ✓ | ✓ | `merchant` |
| `POST /api/simulator/merchant/fee` | — | — | ✓ (вызывает Switch) | `merchant` — открыт извне (D14) |
| `GET /api/simulator/merchants` | — | ✓ | ✓ (merchant-acquirer) | ✗ (D12) |
| `GET /api/dashboard/stats`, `/recent` | ✓ | ✓ | ✓ | `dashboard` |
| `GET /api/dashboard/charts` | — | ✓ | ✓ | `dashboard` |
| `WS /ws/transactions` | ✓ | ✓ | ✓ (Logger) | ✗ (R-5) |
| `GET /switch-docs`, `/logger-docs`, `/cards-docs`, `/terminal-docs`, `/merchant-docs` | — | — | — | ✓ (только конфигурация) |
| `POST /api/internal/route` (Switch) | ✓ | — | ✓ | только через RewritePath |
| `POST /api/internal/authorize` (Authorization) | ✓ | — | ✓ | — |
| `POST /api/internal/rollback` (Authorization) | — | — | ✓ | — |
| `POST /api/internal/log` (Logger) | ✓ | — | ✓ (основной путь — RabbitMQ) | — |
| `/api/bins/**` (Card Management) | — | — | ✓ | — (нет маршрута) |

Расхождения перечней: внутренние `reserve`, `rollback`, `fee`, `bulk-update` доступны извне через Gateway; `GET /api/simulator/merchants` и WebSocket не маршрутизируются; `terminal/start` и `terminal/status` из OpenAPI не реализованы (в коде другие имена); `POST /api/internal/rollback` и `/api/bins/**` нигде не задокументированы; порты в `servers` OpenAPI не совпадают с `architecture.md` и `.env.example` (R-4).

Вне покрытия: `/api/bins/**` (не маршрутизирован, не участвует в цепочке авторизации — справочник для создания карт), `/api/transactions/export` (CSV-выгрузка, не синхронный JSON-контракт; параметры фильтра те же, что у поиска), actuator и `/docs` (инфраструктура), WebSocket (не HTTP).

### 1.2. Покрытие статус-кодов

| Эндпоинт | Проверяемые статус-коды | Кол-во проверок | Статус |
|---|---|:-:|---|
| `GET /health` | 200 | 1 | покрыт; 503 (degraded) — вне (раздел 5) |
| `POST /api/cards` | 201, 400, 404 | 18 + 3 дефекта | покрыт; 409 недостижим (R-1) |
| `GET /api/cards` | 200, 400, 413 | 6 | покрыт |
| `POST /api/cards/generate` | 201, 400, 404 | 6 | покрыт |
| `GET /api/cards/{pan}` | 200 (MISS/HIT), 400, 404 | 7 + 2 дефекта | покрыт |
| `PATCH /api/cards/{pan}` | 200, 400, 404 | 6 | покрыт |
| `DELETE /api/cards/{pan}` | 204, 404 | 1 | покрыт |
| `POST /api/cards/bulk-update` | 200, 400 | 4 | покрыт |
| `POST /api/cards/{pan}/reserve` | 200, 400, 402, 404, 409 | 11 | покрыт |
| `POST /api/cards/{pan}/rollback` | 200, 404, 409 | 2 + 1 дефект | покрыт; 400 — по аналогии с reserve (общий `@Rrn`) |
| `POST /api/transactions` | 200, 400, 429 | 41 (валидация) + 24 (исходы) + 4 (цепочка) + 1 | покрыт; 503 — вне (раздел 5) |
| `GET /api/transactions/search` | 200, 400 | 30 + 2 дефекта | покрыт |
| `POST /api/simulator/terminal/run` | 200, 400 | 4 + 1 дефект | покрыт; 422/502 — вне |
| `POST …/terminal/start-continuous`, `…/stop` | 200, 400, 422 | 2 | покрыт |
| `POST /api/simulator/merchant/run` | 200, 400, 404 | 6 | покрыт; 502/500 — вне |
| `POST /api/simulator/merchant/fee` | 400, 404 | 1 | частично: 200 — вне |
| `GET /api/simulator/merchants` (через Gateway) | — | 1 дефект | не маршрутизирован |
| `GET /api/dashboard/stats` | 200 | 2 | покрыт |
| `GET /api/dashboard/recent` | 200, 400 | 5 | покрыт |
| `GET /api/dashboard/charts` | 200, 400 | 4 | покрыт |
| `GET /*-docs` | 200 | 5 | покрыт |
| Путь без маршрута / `GET /api/transactions` | 404 (Gateway / Logger) | 2 | покрыт |
| `POST /api/internal/route` | 200, 400 | 3 | покрыт |
| `POST /api/internal/authorize` | 200, 400, 403, 404, 422 | 8 | покрыт; 503 — вне |
| `POST /api/internal/rollback` | 200, 400, 404, 409 | 3 | покрыт; 503 — вне |
| `POST /api/internal/log` | 200, 201, 400, 409 | 11 | покрыт; 503/500 — вне |

Итого: 218 зелёных проверок (с учётом параметризованных строк) и 14 тестов известных дефектов (`@KnownDefect`, раздел 4).

---

## 2. Бизнес-отказы

Код и причина всегда проверяются вместе (`responseCode` + `declineReason`): у CARD_BLOCKED, CARD_INACTIVE и UNKNOWN_REASON общий код 05, у CARD_NOT_FOUND и TRANSACTION_NOT_FOUND — 14. При каждом отказе дополнительно проверяется, что `rrn` и `authCode` равны null, а баланс карты не изменился.

| Исход | Код | Причина | Путь достижения | Способ подготовки данных | Статус |
|---|:-:|---|---|---|---|
| Одобрено | 00 | — (`declineReason` = null) | — | новая карта, сумма < баланса и лимитов | покрыт |
| Карта не найдена | 14 | CARD_NOT_FOUND | (1) данные запроса: BIN не маршрутизируется — отказ формирует **Switch** | PAN с BIN 510000 | покрыт |
| | | | (2) данные запроса: BIN известен, PAN нет в CMS — отказ формирует **Authorization** | случайный PAN с BIN 400000 | покрыт |
| | | | (3) состояние карты: карта удалена | `DELETE /api/cards/{pan}` | покрыт |
| Карта заблокирована | 05 | CARD_BLOCKED | состояние карты | `PATCH status=BLOCKED` | покрыт |
| Карта неактивна | 05 | CARD_INACTIVE | состояние карты | `PATCH status=INACTIVE` | покрыт |
| Срок истёк | 54 | CARD_EXPIRED | (1) состояние карты: статус EXPIRED | `PATCH status=EXPIRED` | покрыт |
| | | | (2) данные запроса: `transmissionDateTime` после конца месяца `expiryDate` | карта ACTIVE, дата 1-го числа следующего месяца 00:00:00Z | покрыт |
| Недостаточно средств | 51 | INSUFFICIENT_FUNDS | (1) данные запроса: сумма = баланс + 1 | новая карта с балансом B | покрыт |
| | | | (2) состояние карты: баланс уменьшен | `PATCH availableBalance` | покрыт |
| Превышен лимит | 61 | EXCEEDS_AMOUNT_LIMIT | (1) данные запроса: сумма > дневного лимита | новая карта с лимитом D | покрыт |
| | | | (2) состояние карты: лимит снижен | `PATCH dailyLimit` | покрыт |
| | | | (3) накопление: дневной / месячный лимит исчерпан предыдущими операциями | серия транзакций с заданными датами | покрыт |
| Authorization недоступен | 05 | Authorization service unavailable | данные запроса, проходящие Gateway, но отклоняемые Authorization (D3) | `stan` из 5 цифр | зафиксирован как дефект D3 |
| CMS недоступен / ошибка резерва / БД | 96 | SERVICE_UNAVAILABLE, RESERVATION_FAILED, DB_UNAVAILABLE | отказ инфраструктуры | — | вне (раздел 5) |
| Системная ошибка Switch | 96 | System error | брокер недоступен после APPROVED | — | вне (раздел 5) |
| Неизвестная причина | 05 | UNKNOWN_REASON | некорректный ответ CMS | — | вне: недостижим через API |
| Откат: повтор | 05 | ALREADY_ROLLED_BACK | повтор `POST /api/internal/rollback` | одобренная транзакция + откат | покрыт |
| Откат: транзакция не найдена | 14 | TRANSACTION_NOT_FOUND | неизвестный RRN | случайный RRN | покрыт |

**Почему важны разные пути.** Один и тот же исход формируется разными сервисами и по разным данным, поэтому у путей разные побочные признаки:
- CARD_NOT_FOUND через неизвестный BIN формирует Switch: `mti` = 0110, `processingTimeMs` = 0, в журнале `issuerId` = null, Authorization не вызывается. Через неизвестный PAN отказ формирует Authorization: `mti` = 0100 (D1), в журнале `issuerId` = ISS001.
- CARD_EXPIRED по статусу срабатывает на шаге проверки статуса, до сравнения дат. По дате срабатывает при ACTIVE-карте, а граница зависит только от `transmissionDateTime`.
- Отказ по состоянию проверяет, что Authorization читает карту и лимиты заново при каждой операции (изменение через PATCH действует сразу). Отказ по данным проверяет сами границы сравнения.

Порядок проверок (статус → срок → баланс → лимиты) подтверждён тестами `cardStatusIsCheckedFirst` (TC-AUTH-MC-01) и `balanceIsCheckedBeforeLimits` (TC-AUTH-MC-02). Отсутствие побочных эффектов у отказа подтверждает `declineHasNoSideEffects` (TC-AUTH-MC-03).

---

## 3. Валидация

| Поле | Правило | Классы | Границы | Кол-во проверок |
|---|---|---|---|:-:|
| `POST /api/transactions`: все обязательные поля (11) | обязательность | отсутствует; строка из пробелов | — | 11 + 9 |
| `mti` | = "0100" | 0200, 0110, длина 3 | — | 3 |
| `pan` | ровно 16 цифр | буква, пробел | 15 / 17 цифр | 4 |
| `amount` | > 0 | отрицательное, дробное отрицательное | 0; минимально допустимое 1 → 200 | 3 + 1 |
| `currencyCode` | длина 3 | — | 2 / 4 символа; буквы — D4 | 2 + 1 дефект |
| `mcc` | 4 цифры | буква | 3 / 5 цифр | 3 |
| `stan` | String(6) | — | 5 цифр — D3 | 1 дефект |
| тело запроса | валидный JSON-объект | `{`, массив, неверный тип, неверная дата, `null` | — | 5 |
| `POST /api/cards`: `bin` | 6 цифр, обязателен | буква, отсутствует, неизвестный BIN (404) | 5 / 7 цифр | 5 |
| `cardholderName` | `^[A-Z\s\-.']+$`, обязателен | строчные, цифры, отсутствует | одна буква; апостроф, дефис, точки | 6 |
| `currencyCode` (карта) | 3 цифры, обязателен | буква, отсутствует | 2 / 4 символа | 4 |
| `dailyLimit`, `monthlyLimit` | ≥ 0 | — | −1 / 0; daily > monthly — D11 | 3 + 1 дефект |
| `initialBalance` | ≥ 0 (ожидается) | отрицательный — D10 | — | 1 дефект |
| `generate`: `count`, `bins` | 1…10000; непустой; BIN 6 цифр | пустой список, неверный BIN, неизвестный BIN | 0 / 10001 | 5 |
| `GET /api/cards/{pan}` | 16 цифр | буква | 15 / 17 | 3 |
| `GET /api/cards`: `limit`, `offset`, `bin` | limit 1…10000, offset ≥ 0 | неверный BIN | limit 0 / 1 / 10001; offset −1 | 5 |
| `PATCH`: лимиты | ≥ 0, daily ≤ monthly | daily > monthly | −1 | 3 |
| `bulk-update` | ровно один из `bins`/`pans`; `status` обязателен | оба, ни одного, без статуса | — | 3 |
| `reserve`: `rrn`, `amount` | 12 цифр, обязателен; > 0 | отсутствует | 11 / 13 цифр; amount 0; amount = баланс / баланс + 1 | 6 |
| `GET /api/transactions/search` | limit 1…500, offset ≥ 0, enum `status`, ISO-даты, dateFrom ≤ dateTo | нечисловой limit, неизвестный статус, неверный формат даты | limit 0 / 500 / 501; offset −1 | 9 + 2 дефекта |
| `GET /api/dashboard/recent`: `limit` | 1…500 | отрицательный | 0 / 501 | 3 |
| `GET /api/dashboard/charts` | `granularity` ∈ {hour, day}, ISO-дата | week, неверная дата | — | 2 |
| `terminal/run`, `start-continuous` | count ≥ 1, tps ≥ 1, scenario из enum | неизвестный сценарий; без `tps` — D9 | 0 | 4 + 1 дефект |
| `merchant/run`, `merchant/fee` | count ≥ 1, scenario обязателен и из enum, tps ≥ 1; обязательные поля fee | неизвестный MCC (404) | 0 | 6 |
| `POST /api/internal/log` | ограничения `TransactionRequest` | неверный enum `status` | stan 5, terminalId 9, merchantId 16 символов, amount 0 | 8 |
| `POST /api/internal/authorize`, `/rollback` | `issuerId` обязателен; RRN 12 цифр | — | 11 цифр | 2 |

Для каждого нарушения проверяется не только статус, но и тело: `error`, текст `message` (точное совпадение, где формулировка — часть контракта) и `serviceName` — по нему видно, какой сервис отказал (gateway, card-management, transaction-logger, terminal-simulator, «Merchant acquirer simulator»). Отказы Switch и Authorization приходят в стандартном формате Spring Boot без `serviceName` — это тоже проверяется (`SwitchRouteApiTest`, `AuthorizationInternalApiTest`). Из тела ошибки card-management не следует, какое поле нарушено (D8), а ошибка диапазона дат Logger приходит с пустым сообщением (D7).

---

## 4. Расхождения контракта и реализации

Тесты дефектов проверяют поведение **по контракту** и помечены `@KnownDefect("Dx")`. В основной прогон они не входят (иначе CI всегда красный) и запускаются отдельно: `make api-tests-defects`. В таком прогоне все они должны упасть.

| ID | Декларировано | Наблюдается (по коду; подтверждается тестом) | Источник декларации | Классификация |
|---|---|---|---|---|
| D1 | `AuthorizationResponse.mti` = "0110" | Authorization копирует `mti` запроса: "0100". Только отказ Switch по BIN отдаёт "0110" | спецификация, модель AuthorizationResponse | дефект, средний: потребитель не может опираться на MTI ответа |
| D2 | `Card.expiryDate` — MMYY, `^\d{4}$` | `YearMonth` сериализуется как `2029-11` | спецификация, OpenAPI (schema Card) | дефект формата, высокий: ломает клиентов, разбирающих MMYY |
| D3 | `stan` String(6), ошибка валидации → 400 | Gateway проверяет только наличие. `stan`=12345 доходит до Authorization (400), Switch трижды повторяет запрос (≈3 с) и отвечает 200 DECLINED 05 «Authorization service unavailable». Аналогично для `processingCode` | спецификация (AuthorizationRequest), раздел ошибок `POST /api/transactions` | дефект, высокий: ошибка клиента маскируется под недоступность сервиса и нагружает circuit breaker Switch |
| D4 | `currencyCode` — числовой код ISO 4217 ("643") | `ABC` принимается и одобряется | спецификация, OpenAPI (`pattern ^\d{3}$` у Card и в Logger) | дефект валидации, средний |
| D5 | GET карты отдаёт актуальное состояние | Кеш Gateway (5 мин) сбрасывается только на 200/201 не-GET запросах через Gateway. Резерв Authorization идёт в CMS напрямую, DELETE отвечает 204 — кеш не сбрасывается, `X-Cache: HIT` с устаревшим балансом | спецификация (`GET /api/cards/{pan}`), ResponseCachingGatewayFilterFactory | дефект, высокий: устаревший баланс у потребителя |
| D6 | откат возвращает зарезервированную сумму | `rollback` с тем же RRN и другой суммой принимается, зачисляется сумма из запроса | OpenAPI (rollback), смысл операции | дефект, высокий: совпадение ключа при расхождении данных не обнаруживается |
| D7 | ответ 400 указывает нарушенное правило | при dateFrom > dateTo `message` пустой (ошибка уровня класса не попадает в `getFieldErrors`) | OpenAPI (400 поиска), требование практики | дефект, низкий |
| D8 | ответ 400 указывает поле | card-management возвращает только текст первой ошибки («Value can not be negative» — одинаково для daily и monthly) | OpenAPI (ErrorResponse) | дефект, низкий |
| D9 | тело `terminal/run` = `{count, scenario}` | без `tps` → 400 (`tps` — `int` с `@Min(1)`) | спецификация §4 | расхождение документации и кода, средний: пример из спецификации не работает |
| D10 | баланс — неотрицательная сумма в копейках | `initialBalance` = −1 принимается | спецификация (Card) | дефект валидации, низкий |
| D11 | daily ≤ monthly (правило `Card.withData`, работает в PATCH) | при создании не проверяется (практика 3, TC3-07) | код PATCH, практика 3 | дефект, низкий |
| D12 | `GET /api/simulator/merchants` доступен через Gateway | маршрута нет → 404 | OpenAPI | расхождение конфигурации, низкий |
| D13 | `pan` в поиске — `^\d{16}$` | любое значение принимается, 200 с пустой выборкой | OpenAPI | расхождение, низкий |
| D14 | внутренние эндпоинты «не доступны извне» | `reserve`, `rollback`, `fee`, `bulk-update` открыты через Gateway | OpenAPI (тег Internal), architecture.md | дефект безопасности, высокий: резерв средств в обход авторизации |
| R-1 | `POST /api/cards` → 409 при совпадении PAN | PAN генерируется сервером, 409 недостижим; неизвестный BIN даёт не задокументированный 404 | спецификация | дефект документации |
| R-2 | `POST /api/internal/authorize` → 200 | отказы возвращаются как 403/404/422/400 (`@ApiResponses` в AuthControllerImpl). Switch читает тело при любом статусе, через Gateway всегда 200. EXCEEDS_AMOUNT_LIMIT → 400, неотличим от ошибки валидации без чтения тела | спецификация §7 | расхождение документации; тесты следуют коду (декларация в `@ApiResponses`) |
| R-3 | коды 12, 30, 41, 43 | никогда не возвращаются: нет статусов Lost/Stolen, ошибки формата дают HTTP 400 | спецификация (коды ответов) | известное ограничение |
| R-4 | `servers`: Switch 8081, Authorization 8082, CMS 8083… | фактически CMS 8081, Switch 8082, Authorization 8083, Merchant 8084, Terminal 8085 | OpenAPI | дефект документации |
| R-5 | `WS /ws/transactions` по базовому URL Gateway | маршрута в Gateway нет, WebSocket обслуживает Logger напрямую | спецификация §6 | расхождение конфигурации; вне области (не HTTP) |
| R-6 | `terminal/start`, `terminal/status` | реализованы `start-continuous` и `stop` | OpenAPI | расхождение документации |
| R-7 | `GET /health` → 200 | при недоступном сервисе 503 и `status`="degraded" | спецификация §1 | дефект документации (поведение корректно) |
| R-8 | сообщение 404 о неизвестном BIN | «BIN not found: Unknown BIN: 123456» — префикс добавляется дважды (`BinIssuerServiceImpl` и конструктор `BinNotFoundException`); обнаружено первым прогоном | код card-management | косметический дефект, низкий; тест фиксирует фактический текст |

Значимость для потребителя оценена по влиянию: деньги и безопасность (D5, D6, D14) — высокая; форматы, ломающие разбор (D2, D3), — высокая; полнота сообщений и документация — низкая.

---

## 5. Обоснование достаточности

**Классы входных данных.**
1. *Исходы авторизации* — каждая ветка `AuthServiceImpl.authorize` и `RoutingService`, достижимая без отказа инфраструктуры (раздел 2). Полнота подтверждена сверкой с перечнем `DeclineOutcome` и фабрик `AuthorizationResponse`. Каждый исход, достижимый разными путями, проверен по каждому пути.
2. *Границы* — по три точки (OFF− / ON / OFF+) для баланса, дневного и месячного лимита и срока карты, плюс смена суток и месяца (практика 2, TC-AUTH-BV-01…16). Порядок проверок и отсутствие побочных эффектов — TC-AUTH-MC-01…03.
3. *Валидация* — каждое правило `TransactionRequestValidator`, `CreateCardRequest`, `ReserveRequest`, `TransactionFilter`, `TransactionRequest`: по классу на нарушение, отдельным запросом, с границами длины и значения (раздел 3). Перечень правил взят из кода, поэтому неполнота валидации относительно спецификации видна как дефекты D3, D4, D10, D11, D13.
4. *Параметры поиска* — все 10 параметров. Фильтры `status`, `dateFrom`, `dateTo`, `merchantId` покрыты попарно:

   | # | status | dateFrom | dateTo | merchantId | Ожидание |
   |:-:|---|---|---|---|---|
   | 1 | — | — | — | — | T1, T2, T3 |
   | 2 | — | 11.03 | 11.03 | M1 | пусто |
   | 3 | APPROVED | — | 11.03 | M1 | T1 |
   | 4 | APPROVED | 11.03 | — | — | T3 |
   | 5 | DECLINED | — | 11.03 | — | T2 |
   | 6 | DECLINED | 11.03 | — | M1 | пусто |

   6 строк покрывают все 30 пар значений (3×2 + 3×2 + 3×2 + 2×2 + 2×2 + 2×2), проверено построчно. `mcc`, `issuerId`, `declineReason` (4 формы запроса + отсутствие совпадений), `limit` и `offset` (страницы, граница 500, страница за концом выборки), пустая выборка, некорректная комбинация (dateFrom > dateTo) и некорректные значения проверены отдельно. `pan` входит в каждый запрос как ключ изоляции.
5. *Повторная доставка* — для трёх идемпотентных операций проверены все исходы:
   - Logger `/api/internal/log`: новый id (201), повтор (200, без дубликата), тот же id с другими данными (409, запись не меняется).
   - CMS `reserve`: повтор с тем же RRN и той же суммой или с другой суммой (409, списано один раз); тот же RRN на другой карте (200).
   - Откат: повтор (409, баланс не меняется); другая сумма при том же RRN — дефект D6.
6. *Асинхронные эффекты* — появление записи в журнале (одобрение и отказ), рост статистики, появление в `recent`. Отсутствие проверяется отдельным приёмом: отправляется более поздний «маркер», ожидается его появление (FIFO-доставка доказывает, что всё более раннее уже обработано), затем `await().during(...)` удерживает условие «по карте ровно одна запись» в окне 2 с. Для баланса при отказе тоже используется окно удержания.
7. *Сквозная цепочка* — Gateway → Switch → Authorization → CMS → RabbitMQ → Logger → поиск через Gateway, с совпадением `rrn`, `authCode`, суммы, мерчанта, терминала и эмитента.

**Изоляция.** Каждый тест создаёт свои карты через API с явными балансом, лимитами и статусом, а также уникальные STAN, RRN, merchantId, terminalId и id журнала. Записи журнала ищутся только по своему PAN или STAN. Rate-limit изолирован уникальным `X-Forwarded-For`. Ни один тест не вызывает через Gateway ответ 5xx: circuit breaker Gateway открывается после 3 ошибок и сломал бы последующие тесты. Тесты D3, которые нагружают circuit breaker Switch, исключены из основного прогона. Фиксированных пауз нет, только Awaitility.

**Осознанно вне покрытия:**
- Отказы инфраструктуры: 503 и `degraded` на `/health`, 503 на `POST /api/transactions` и внутренних эндпоинтах, исходы 96 (SERVICE_UNAVAILABLE, RESERVATION_FAILED, DB_UNAVAILABLE, System error), 502 симуляторов. Для них нужно останавливать контейнеры, а это не контракт HTTP, а интеграционные сценарии модуля 6 (практика 3, TC3-05, TC3-12, TC3-13).
- Доставка через RabbitMQ, повторная доставка брокером, DLQ — модуль 6 (TC3-09, TC3-10).
- `merchant/fee` 200: ключ записи (точное время, STAN, terminalId, сумма, PAN) формирует симулятор, через API его не получить детерминированно.
- 500 card-management на нечитаемый JSON и неверный enum в параметрах. Проверять через Gateway нельзя (circuit breaker), а прямой вызов показывает только отсутствие обработчика — кандидат в дефект для следующей итерации.
- Параллельные авторизации (TC-AUTH-MC-04) — нагрузочные и интеграционные тесты.
- WebSocket, CSV-экспорт, actuator, Swagger UI.

---

## 6. Доказательства работоспособности проверок

| Тест | Внесённое изменение | Результат |
|---|---|---|
| `AuthorizationOutcomesApiTest.nonActiveCardStatus[2]` | В ожидании: `INACTIVE, 05, CARD_BLOCKED` вместо `CARD_INACTIVE`. Код совпадает, причина — нет | `declineReason` expected "CARD_BLOCKED" but was "CARD_INACTIVE" |
| `TransactionValidationApiTest.amountMustBePositive[1]` (amount=0) | Gateway, `TransactionRequestValidator`: `compareTo(BigDecimal.ZERO) <= 0` → `< 0` | ответ 200 вместо 400. |
| `CardReservationApiTest.reserveBalanceBoundary`, `AuthorizationOutcomesApiTest.balanceBoundary[2]` | Card Management, `Card.startReservation`: `compareTo(amount) < 0` → `<= 0` | резерв на всю сумму баланса даёт 402 вместо 200. |
| `TransactionFlowApiTest.approvedTransactionReachesJournal` | Switch, `LoggerClient.log`: вернуть `true` без `convertAndSend` | `ConditionTimeoutException` через 15 с — запись не появилась. |
| **Мутация** `LoggerInternalApiTest.repeatedDeliveryIsIdempotent` | Logger, `TransactionService.store`: удалить ветку `if (existingTransaction.isPresent())`, а в `catch (DataIntegrityViolationException)` выбросить исключение вместо повторного поиска (дедупликация отключена полностью — в сервисе две линии защиты) | 409 «Data integrity violation» вместо 200. |
| **Мутация** `LoggerInternalApiTest.sameIdWithDifferentDataConflicts` | Logger, `TransactionMapper.matches`: всегда `true` | 200 вместо 409. |

Результат `make api-tests-defects`:
[ERROR] Tests run: 14, Failures: 14, Errors: 0, Skipped: 0

---

## 7. Порядок запуска

Требования: Docker с Compose, JDK 21, Maven.

```powershell
docker compose up -d --build

# Основной прогон
mvn -f services/pom.xml "-Papi-tests" test

# Тесты дефектов
mvn -f services/pom.xml "-Papi-tests,known-defects" test

# 3 прогона подряд
1..3 | ForEach-Object { mvn -f services/pom.xml "-Papi-tests" test }
```

Ожидание готовности встроено в тесты: `BaseApiTest` до первого теста ждёт до 3 минут, пока `GET /health` Gateway вернёт 200, а симуляторы ответят на `/health`. Адреса сервисов по умолчанию — порты из `.env.example`, переопределяются через `-Dapi.gateway.url=…` и т. п.

CI: `.github/workflows/api-tests.yml` — автоматически на push в `practice-5-**` и вручную (workflow_dispatch). Пайплайн собирает и поднимает стек, запускает модуль, сохраняет отчёты surefire в артефакт и показывает логи контейнеров при падении.

Стабильность - 3 последовательных прогона:
1) Tests run: 218, Failures: 0, Errors: 0, Skipped: 0
2) Tests run: 218, Failures: 0, Errors: 0, Skipped: 0
3) Tests run: 218, Failures: 0, Errors: 0, Skipped: 0
