# Frontline Tickets API test plan

## Objectives and scope

- Prevent duplicate issuance on retry and overselling of the last ticket.
- Verify catalogue changes, purchase receipts, availability and rejection of invalid requests.
- Cover 13 HTTP operations and 33 documented operation and status combinations across 28 automated scenarios.
- Use the [OpenAPI contract](https://github.com/Darlington-Xavier-Nkum/spring-web-b-frontline-tickets/blob/main/openapi.json) and [purchase rules](https://github.com/Darlington-Xavier-Nkum/spring-web-b-frontline-tickets/blob/main/api-design.md) as the expected behaviour.
- Scope limited to sequential HTTP requests. Concurrent purchases, restart recovery, load testing and the website are excluded.

## Preconditions and entry criteria

- Both repositories checked out. Java 21 and Maven 3.9 available. Port 8080 free.
- Postman for manual exploration. Node.js and npm for Newman and local Allure generation. Docker for the container run.
- From the [API checkout](https://github.com/Darlington-Xavier-Nkum/spring-web-b-frontline-tickets), start the server with a disposable H2 database.

```sh
mvn spring-boot:run "-Dspring-boot.run.arguments=--spring.datasource.url=jdbc:h2:mem:frontline"
```

- Keep the server running. In a second terminal, run `curl -i http://localhost:8080/api/events` (use `curl.exe` in Windows PowerShell) or send the same GET in Postman.
- Begin when the response is `200` with a JSON array. An empty array is valid. If startup or the readiness check fails, record the run as blocked and inspect the server log.
- Use `http://localhost:8080` as the base URL. No authentication is required. Send `Accept: application/json` and `Content-Type: application/json` for JSON requests.

## Test data

- Start each scenario with fresh records. Use IDs returned by the API. Seed data and test order are irrelevant.
- **Event** — POST `/api/events` with the body below. Expect `201` and save `id` as `eventId`.

```json
{"name":"Highlife","venue":"Accra","startsAt":"2030-05-01T19:30:15"}
```

- **Ticket type** — POST `/api/events/{eventId}/ticket-types`. Set `capacity` to the scenario value. Expect `201` and save `id` as `typeId`.

```json
{"name":"Standard","price":25.5,"capacity":1}
```

- **Purchase** — POST `/api/events/{eventId}/claims`. Replace `42` with the numeric `typeId`. Generate a fresh UUID for the `Idempotency-Key` header and save it with the request. Reuse it only when specified.

```json
{"ticketTypeId":42,"buyerReference":"order-1"}
```

- **First sale** — expect `201`. Save the receipt, including `id`, `issuedAt` and the `Location` header.
- **Stock check** — GET `/api/events/{eventId}/ticket-types/{typeId}/availability`. Expect `200`. Compare `capacity`, `issued` and `available` with the expected counts.

## Response checks

Apply these checks to every scenario. Additional JSON properties are allowed.

- **Success** — verify the HTTP status. Require JSON content type for responses with a body. A `204` response must have an empty body.
- **Event** — positive integer `id` and submitted `name`, `venue` and local `startsAt`.
- **Ticket type** — positive integer `id`, parent `eventId`, submitted `name`, numeric `price` and integer `capacity`.
- **Creation** — event and ticket type `Location` values equal the absolute URL of the new resource.
- **Receipt** — UUID `id`, UTC issue instant `issuedAt`, `buyerReference`, `eventId`, `eventName`, `venue`, `startsAt`, `ticketTypeId`, `categoryName` and numeric `price` at purchase. Both successful claim statuses require `Location: /api/claims/{id}`.
- **Errors** — JSON body with a parseable `timestamp`, matching numeric `status`, `error`, `message` and a `fields` object.
  - `400 Bad Request` — `Invalid request` and a nonblank detail for each listed field.
  - `404 Not Found` — message identifying the missing resource and empty `fields`.
  - `409 Conflict` — scenario-specific message and empty `fields`.

## Critical purchase scenarios

Each case starts with a fresh event and ticket type. Run the first sale before the second request.

### C01 — Retry with spare capacity

- **Test** — `retryWithSpareCapacityIssuesOnlyOneTicket`
- **Given** — capacity two and a successful first sale for `order-1`.
- **When** — repeat the same POST with the original key, event, type and buyer.
- **Then** — `200`, identical receipt ID, issue time, purchase details and Location. Stock shows one issued and one available.
- **Risk** — a second sale could succeed while a place remains. The stock check detects an extra sale even if the first receipt is returned.

### C02 — Retry after the last sale

- **Test** — `retryAfterSelloutReturnsOriginalReceipt`
- **Given** — capacity one and a successful first sale for `order-1`.
- **When** — repeat the original POST with the same key and body.
- **Then** — `200`, identical receipt and Location. Stock shows one issued and zero available.

### C03 — Sold-out purchase

- **Test** — `soldOutTypeRejectsAnotherPurchase`
- **Given** — capacity one and a successful first sale for `order-1`.
- **When** — submit another POST for the same type with `order-2` and a fresh key.
- **Then** — `409` with `Ticket type is sold out`. Stock shows one issued and zero available.
- **Risk** — a reused key can cause a different `409`. A fresh key isolates the capacity check.

## Remaining scenarios

Each test name maps to one JUnit method and one Allure result. Use the sample data above unless a row specifies a change.

### Claims, receipts and availability

- POST `/api/events/{eventId}/claims`
- GET `/api/claims/{id}`
- GET `/api/events/{eventId}/ticket-types/{typeId}/availability`

| ID and test | Given | When | Then |
| --- | --- | --- | --- |
| C04 `changedBuyerCannotReusePurchaseKey` | Capacity two, first sale complete | Repeat with the same key and `order-2` | 409, `Purchase key already used for another claim`. One issued, one available |
| C05 `freshKeyBuysAnotherTicketWithIdenticalDetails` | Capacity two, first sale complete | Repeat with a fresh key and identical body | 201, distinct receipt ID. Two issued, zero available |
| C06 `receiptSurvivesCatalogueDeletion` | Capacity one, first sale complete | DELETE the event, then GET the receipt by ID | 204, then 200 with the original ID, issue time and all purchase details |
| C07 `missingKeyIsRejected` | Capacity one | Omit the key header | 400, `Idempotency-Key`. Zero issued, one available |
| C08 `malformedKeyIsRejected` | Capacity one | Send `invalid` as the key | 400, `Idempotency-Key` |
| C09 `invalidPurchaseDoesNotReserveKey` | Capacity one | Submit type ID 0 and a single space as buyer. Correct both and reuse the key | 400, `ticketTypeId` and `buyerReference`. Then 201, one issued, zero available |
| C10 `oversizedBuyerReferenceIsRejected` | Capacity one | Send 129 copies of `a` as buyer | 400, `buyerReference`. Zero issued, one available |
| C11 `missingEventCannotIssueTicket` | Type created, parent event deleted | Claim using the deleted event ID | 404, `Event {eventId} not found` |
| C12 `ticketFromAnotherEventIsRejected` | Two events, type under the second | Claim that type under the first event | 404, `Ticket type not found for event` |
| C13 `unknownReceiptReturnsNotFound` | A fresh, unused UUID | GET the receipt by that UUID | 404, `Claim not found` |
| C14 `malformedReceiptIdIsRejected` | API ready | GET receipt ID `invalid` | 400, `id` |
| C15 `malformedTypeIdIsRejected` | Existing event | GET availability with type ID `invalid` | 400, `typeId` |
| C16 `deletedTypeHasNoAvailability` | Type deleted under an existing event | GET availability for that type | 404, `Ticket type not found for event` |

### Events

- GET and POST `/api/events`
- GET, PUT and DELETE `/api/events/{id}`

| ID and test | Given | When | Then |
| --- | --- | --- | --- |
| E01 `createdEventCanBeRetrieved` | Valid event body | POST, then GET the returned ID | 201 with Location, then 200 with the same event |
| E02 `listIncludesNewEventAndExcludesDeletedEvent` | Two events, second deleted | GET the collection | 200 array. First ID appears once, second absent. Each record has valid event fields |
| E03 `updatePersistsAllEventFields` | Existing event | PUT `Jazz`, `Kumasi`, `2031-02-02T15:00:30`, then GET | Both 200 with the same ID and all three updated values |
| E04 `creationRequiresAllEventFields` | API ready | POST only `{"name":" "}` | 400, `name`, `venue`, `startsAt` |
| E05 `invalidUpdatePreservesEvent` | Existing event | PUT only `{"name":"Jazz"}`, then GET | 400, `venue` and `startsAt`. GET returns 200 with original values |
| E06 `deletedEventCannotBeReadUpdatedOrDeletedAgain` | Existing event | DELETE, then GET, PUT the original body and DELETE again | 204, then three 404 responses identifying the event |

### Ticket types

- GET and POST `/api/events/{eventId}/ticket-types`
- GET, PUT and DELETE `/api/events/{eventId}/ticket-types/{id}`

| ID and test | Given | When | Then |
| --- | --- | --- | --- |
| T01 `createdTypeCanBeRetrievedAndListed` | New event | GET list, POST capacity two, GET item and list | 200 empty array, 201 with Location, 200 matching item, 200 array containing only that item |
| T02 `updateAllowsFreeTicketsAndPersistsChanges` | Type with capacity two | PUT `Guest`, price 0 and capacity 3, then GET | Both 200 with the original IDs and updated values |
| T03 `negativePriceAndZeroCapacityAreRejected` | New event | POST `VIP`, price -1 and capacity 0 | 400, `price` and `capacity` |
| T04 `invalidUpdatePreservesTicketType` | Capacity one | PUT capacity 0 with other values unchanged, then GET | 400, `capacity`. GET returns 200 with original values |
| T05 `deletedEventCannotListOrCreateTypes` | Deleted event | GET its types and POST a valid type | Both 404 identifying the deleted event |
| T06 `deletedTypeCannotBeReadUpdatedOrDeletedAgain` | Existing type | DELETE, then GET, PUT capacity two and DELETE again | 204, then three 404 responses identifying the type and event |

## Execution and exit criteria

- **Regression** — run `mvn clean test` in the test repository. REST Assured sends the requests. JUnit 5 evaluates the assertions.
- **Postman** — import the [collection](postman/Frontline.postman_collection.json), set `baseUrl` and run all 15 requests in order. The collection saves IDs and the purchase key between requests. For command-line execution, run `npx --yes newman@6.2.1 run postman/Frontline.postman_collection.json` from the test repository.
- **Local report** — run `npx --yes allure-commandline@2.34.1 generate target/surefire-reports --single-file --clean -o target/allure-report` after Maven. Open `target/allure-report/index.html`.
- **Pipeline** — each push to the test repository starts the [workflow](.github/workflows/api-tests.yml). Download `frontline-results` and open `allure-report/index.html`. Check the Newman step separately.
- **Pass** — 28 JUnit cases passed, zero failures, errors or skips, all 15 Postman assertions passed and all 28 results present in Allure.
- **Failure** — record the case ID, API revision, request, expected and actual responses, and stock counts where relevant. Retain the failing report. Rerun the affected case after correction, then the full suite.
- **Optional single case** — run `mvn clean test "-Dtest=ClaimTest#retryAfterSelloutReturnsOriginalReceipt"`. Use the corresponding method and class (`ClaimTest`, `EventTest` or `TicketTypeTest`). Rerun `mvn clean test` before generating the full report.
- **Cleanup** — stop the local API with Ctrl+C. The in-memory database is discarded. Restart for a clean run.
