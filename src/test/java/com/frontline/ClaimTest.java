package com.frontline;

import static com.frontline.Api.START;
import static com.frontline.Api.assertError;
import static com.frontline.Api.createEvent;
import static com.frontline.Api.createType;
import static com.frontline.Api.integer;
import static com.frontline.Api.json;
import static com.frontline.Api.request;
import static com.frontline.Api.text;
import static com.frontline.Api.types;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClaimTest {
  private final String key = UUID.randomUUID().toString();
  private long eventId;
  private String claims;

  @BeforeEach
  void setUp() {
    eventId = createEvent();
    claims = "/api/events/" + eventId + "/claims";
  }

  @Test
  void retryAfterSelloutReturnsOriginalReceipt() {
    long typeId = createType(eventId, 1);
    JsonNode original = receipt(claim(typeId, key, "order-1"), 201, typeId);

    JsonNode replay = receipt(claim(typeId, key, "order-1"), 200, typeId);

    assertEquals(original.get("id"), replay.get("id"));
    assertEquals(original.get("issuedAt"), replay.get("issuedAt"));
    assertInventory(typeId, 1, 1);
  }

  @Test
  void retryWithSpareCapacityIssuesOnlyOneTicket() {
    long typeId = createType(eventId, 2);
    JsonNode original = receipt(claim(typeId, key, "order-1"), 201, typeId);

    JsonNode replay = receipt(claim(typeId, key, "order-1"), 200, typeId);

    assertEquals(original.get("id"), replay.get("id"));
    assertEquals(original.get("issuedAt"), replay.get("issuedAt"));
    assertInventory(typeId, 2, 1);
  }

  @Test
  void soldOutTypeRejectsAnotherPurchase() {
    long typeId = createType(eventId, 1);
    receipt(claim(typeId, key, "order-1"), 201, typeId);

    Response rejected = claim(typeId, UUID.randomUUID().toString(), "order-2");

    assertError(rejected, 409, "Ticket type is sold out");
    assertInventory(typeId, 1, 1);
  }

  @Test
  void concurrentRetriesShareOneReceipt() throws Exception {
    long typeId = createType(eventId, 2);

    var responses =
        race(claimRequest(typeId, key, "order-1"), claimRequest(typeId, key, "order-1"));

    int created = responses.getFirst().statusCode() == 201 ? 0 : 1;
    JsonNode original = receipt(responses.get(created), 201, typeId);
    JsonNode replay = receipt(responses.get(1 - created), 200, typeId);
    assertEquals(original.get("id"), replay.get("id"));
    assertEquals(original.get("issuedAt"), replay.get("issuedAt"));
    assertInventory(typeId, 2, 1);
  }

  @Test
  void concurrentBuyersCannotOversellLastTicket() throws Exception {
    long typeId = createType(eventId, 1);
    String otherKey = UUID.randomUUID().toString();

    var responses =
        race(claimRequest(typeId, key, "order-1"), claimRequest(typeId, otherKey, "order-2"));

    int winner = responses.getFirst().statusCode() == 201 ? 0 : 1;
    receipt(responses.get(winner), 201, typeId, winner == 0 ? "order-1" : "order-2");
    assertError(responses.get(1 - winner), 409, "Ticket type is sold out");
    assertInventory(typeId, 1, 1);
  }

  @Test
  void changedBuyerCannotReusePurchaseKey() {
    long typeId = createType(eventId, 2);
    receipt(claim(typeId, key, "order-1"), 201, typeId);

    Response rejected = claim(typeId, key, "order-2");

    assertError(rejected, 409, "Purchase key already used for another claim");
    assertInventory(typeId, 2, 1);
  }

  @Test
  void freshKeyBuysAnotherTicketWithIdenticalDetails() {
    long typeId = createType(eventId, 2);
    JsonNode first = receipt(claim(typeId, key, "order-1"), 201, typeId);

    Response second = claim(typeId, UUID.randomUUID().toString(), "order-1");

    assertNotEquals(first.get("id"), receipt(second, 201, typeId).get("id"));
    assertInventory(typeId, 2, 2);
  }

  @Test
  void receiptSurvivesCatalogueDeletion() {
    long typeId = createType(eventId, 1);
    JsonNode original = receipt(claim(typeId, key, "order-1"), 201, typeId);
    request().delete("/api/events/" + eventId).then().statusCode(204);
    String id = text(original, "id");

    JsonNode saved = json(request().when().get("/api/claims/" + id), 200);

    assertReceipt(saved, typeId, "order-1");
    assertEquals(id, text(saved, "id"));
    assertEquals(original.get("issuedAt"), saved.get("issuedAt"));
  }

  @Test
  void missingKeyIsRejected() {
    long typeId = createType(eventId, 1);
    Response response =
        request()
            .body(Map.of("ticketTypeId", typeId, "buyerReference", "order-1"))
            .when()
            .post(claims);

    assertError(response, 400, "Invalid request", "Idempotency-Key");
    assertInventory(typeId, 1, 0);
  }

  @Test
  void malformedKeyIsRejected() {
    long typeId = createType(eventId, 1);
    assertError(claim(typeId, "invalid", "order-1"), 400, "Invalid request", "Idempotency-Key");
  }

  @Test
  void invalidPurchaseDoesNotReserveKey() {
    long typeId = createType(eventId, 1);
    assertError(claim(0, key, " "), 400, "Invalid request", "ticketTypeId", "buyerReference");

    receipt(claim(typeId, key, "order-1"), 201, typeId);
    assertInventory(typeId, 1, 1);
  }

  @Test
  void buyerReferenceAccepts128UnicodeCodePoints() {
    long typeId = createType(eventId, 1);
    String buyer = "a".repeat(127) + "🎟";

    Response response = claim(typeId, key, buyer);

    receipt(response, 201, typeId, buyer);
    assertInventory(typeId, 1, 1);
  }

  @Test
  void emptyBuyerReferenceIsRejected() {
    long typeId = createType(eventId, 1);
    assertError(claim(typeId, key, ""), 400, "Invalid request", "buyerReference");
    assertInventory(typeId, 1, 0);
  }

  @Test
  void emptyObjectReportsBothMissingFields() {
    Response response = request().header("Idempotency-Key", key).body("{}").when().post(claims);
    assertError(response, 400, "Invalid request", "ticketTypeId", "buyerReference");
  }

  @Test
  void malformedJsonIdentifiesTheRequestBody() {
    Response response =
        request().header("Idempotency-Key", key).body("invalid").when().post(claims);
    assertError(response, 400, "Invalid request", "body");
  }

  @Test
  void fractionalTicketTypeIdIsRejected() {
    Response response =
        request()
            .header("Idempotency-Key", key)
            .body(Map.of("ticketTypeId", 1.5, "buyerReference", "order-1"))
            .when()
            .post(claims);
    assertError(response, 400, "Invalid request", "ticketTypeId");
  }

  @Test
  void deletedTicketTypeCannotIssueTicket() {
    long typeId = createType(eventId, 1);
    request().delete(types(eventId) + "/" + typeId).then().statusCode(204);
    assertError(claim(typeId, key, "order-1"), 404, "Ticket type not found for event");
  }

  @Test
  void oversizedBuyerReferenceIsRejected() {
    long typeId = createType(eventId, 1);
    assertError(claim(typeId, key, "a".repeat(129)), 400, "Invalid request", "buyerReference");
    assertInventory(typeId, 1, 0);
  }

  @Test
  void missingEventCannotIssueTicket() {
    long typeId = createType(eventId, 1);
    request().delete("/api/events/" + eventId).then().statusCode(204);
    assertError(claim(typeId, key, "order-1"), 404, "Event " + eventId + " not found");
  }

  @Test
  void ticketFromAnotherEventIsRejected() {
    long otherType = createType(createEvent(), 1);
    assertError(claim(otherType, key, "order-1"), 404, "Ticket type not found for event");
  }

  @Test
  void unknownReceiptReturnsNotFound() {
    assertError(request().get("/api/claims/" + UUID.randomUUID()), 404, "Claim not found");
  }

  @Test
  void malformedReceiptIdIsRejected() {
    assertError(request().get("/api/claims/invalid"), 400, "Invalid request", "id");
  }

  @Test
  void malformedTypeIdIsRejected() {
    Response response = request().when().get(types(eventId) + "/invalid/availability");
    assertError(response, 400, "Invalid request", "typeId");
  }

  @Test
  void deletedTypeHasNoAvailability() {
    String path = types(eventId) + "/" + createType(eventId, 1);
    request().delete(path).then().statusCode(204);
    assertError(request().get(path + "/availability"), 404, "Ticket type not found for event");
  }

  private Response claim(long typeId, String purchaseKey, String buyer) {
    return claimRequest(typeId, purchaseKey, buyer).when().post(claims);
  }

  private RequestSpecification claimRequest(long typeId, String purchaseKey, String buyer) {
    return request()
        .header("Idempotency-Key", purchaseKey)
        .body(Map.of("ticketTypeId", typeId, "buyerReference", buyer));
  }

  private List<Response> race(RequestSpecification first, RequestSpecification second)
      throws Exception {
    CyclicBarrier start = new CyclicBarrier(2);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var left = pool.submit(() -> sendWhenReady(first, start));
      var right = pool.submit(() -> sendWhenReady(second, start));
      return List.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS));
    }
  }

  private Response sendWhenReady(RequestSpecification purchase, CyclicBarrier start)
      throws Exception {
    start.await(5, TimeUnit.SECONDS);
    return purchase.when().post(claims);
  }

  private JsonNode receipt(Response response, int status, long typeId) {
    return receipt(response, status, typeId, "order-1");
  }

  private JsonNode receipt(Response response, int status, long typeId, String buyer) {
    JsonNode body = json(response, status);
    assertReceipt(body, typeId, buyer);
    assertEquals("/api/claims/" + text(body, "id"), response.header("Location"));
    return body;
  }

  private void assertReceipt(JsonNode body, long typeId, String buyer) {
    String id = text(body, "id");
    assertEquals(UUID.fromString(id).toString(), id);
    Instant.parse(text(body, "issuedAt"));
    assertEquals(buyer, text(body, "buyerReference"));
    assertEquals(eventId, integer(body, "eventId"));
    assertEquals("Highlife", text(body, "eventName"));
    assertEquals("Accra", text(body, "venue"));
    assertEquals(START, text(body, "startsAt"));
    assertEquals(typeId, integer(body, "ticketTypeId"));
    assertEquals("Standard", text(body, "categoryName"));
    assertTrue(body.required("price").isNumber(), "price must be numeric");
    assertEquals(25.5, body.get("price").doubleValue(), "price");
  }

  private void assertInventory(long typeId, int capacity, int issued) {
    String path = types(eventId) + "/" + typeId + "/availability";
    JsonNode stock = json(request().when().get(path), 200);
    assertEquals(capacity, integer(stock, "capacity"), "capacity");
    assertEquals(issued, integer(stock, "issued"), "issued");
    assertEquals(capacity - issued, integer(stock, "available"), "available");
  }
}
