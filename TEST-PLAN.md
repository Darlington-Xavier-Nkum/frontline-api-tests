# Frontline API test plan

- 13 operations covered by [OpenAPI](https://github.com/Darlington-Xavier-Nkum/spring-web-b-frontline-tickets/blob/main/openapi.json).
- Postman collection run in order against a disposable database.
- REST Assured and JUnit 5 regression suite. Run `mvn clean test` from the test project with the API at `http://localhost:8080`.
- Create fresh events, ticket types and purchase keys per scenario. Use returned IDs.
- Assertion failures and stack traces recorded in Allure.

## Purchase guarantees

- `retryAfterSelloutReturnsOriginalReceipt`
  - Set capacity to one. Claim it with a UUID in `Idempotency-Key`. Expect 201.
  - Repeat the same key, event, ticket type and buyer. Expect 200.
  - Compare receipt fields, including ID and issue time, and both Location headers.
  - Check one issued and zero available. A retry must succeed even after sellout.
- `retryWithSpareCapacityIssuesOnlyOneTicket`
  - Repeat the purchase with capacity two. Expect the original receipt and one place left.
- `soldOutTypeRejectsAnotherPurchase`
  - Sell the only place. Submit a different buyer and fresh key.
  - Expect 409 with a sold-out error. Check one issued and zero available.
- Reuse a key with changed details while capacity remains. Expect 409 and one sale.
- Repeat identical details with a fresh key and spare capacity. Expect two distinct receipts.

## Coverage

Paths below use `E = /api/events`, `T = E/{eventId}/ticket-types`.

| Method and path | Success | Negative or boundary case |
| --- | --- | --- |
| GET E | 200, created event in list | Deleted event absent |
| POST E | 201, event and Location | 400, blank name or missing venue and start |
| GET E/{id} | 200, saved event | 404, deleted event |
| PUT E/{id} | 200, changes persisted | 400, invalid event. 404, missing event |
| DELETE E/{id} | 204, empty body | 404, repeated delete |
| GET T | 200, event's types | Empty list. 404, missing event |
| POST T | 201, type and Location | 400, invalid price or capacity. 404, missing event |
| GET T/{id} | 200, saved type | 404, missing type |
| PUT T/{id} | 200, changes persisted | 400, invalid type. 404, missing type |
| DELETE T/{id} | 204, empty body | 404, repeated delete |
| GET T/{typeId}/availability | 200, capacity, issued and available | 400, malformed ID. 404, missing type |
| POST E/{eventId}/claims | 201, receipt. 200, replay | 400, invalid header or body. 404, missing event or type. 409, key conflict or sellout |
| GET /api/claims/{id} | 200, original receipt after catalogue deletion | 400, malformed UUID. 404, unknown UUID |

## Assertions

- Check status and JSON content type for every body. Check the resource URI on creation and replay.
- Compare all documented fields with submitted or stored values. Allow additional properties.
- Check UUIDs and timestamps. Event start times are local in this API. Issue and error times are instants.
- Check error timestamp, status, `error`, message and fields. Require details for invalid fields and an empty map for missing resources and conflicts.
