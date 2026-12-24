package com.frontline;

import static com.frontline.Api.BASE_URL;
import static com.frontline.Api.EVENTS;
import static com.frontline.Api.assertError;
import static com.frontline.Api.createEvent;
import static com.frontline.Api.createType;
import static com.frontline.Api.integer;
import static com.frontline.Api.json;
import static com.frontline.Api.request;
import static com.frontline.Api.standard;
import static com.frontline.Api.text;
import static com.frontline.Api.types;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import io.restassured.response.Response;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TicketTypeTest {
  private long eventId;
  private String path;

  @BeforeEach
  void setUp() {
    eventId = createEvent();
    path = types(eventId);
  }

  @Test
  void createdTypeCanBeRetrievedAndListed() {
    JsonNode empty = json(request().get(path), 200);
    assertTrue(empty.isArray() && empty.isEmpty(), "New event should have no ticket types");

    Response response = request().body(standard(2)).when().post(path);

    JsonNode created = json(response, 201);
    long id = integer(created, "id");
    assertTrue(id > 0);
    String item = path + "/" + id;
    assertEquals(BASE_URL + item, response.header("Location"));
    assertType(created, id, standard(2));
    assertType(json(request().get(item), 200), id, standard(2));
    JsonNode list = json(request().get(path), 200);
    assertTrue(list.isArray());
    assertEquals(1, list.size());
    assertType(list.get(0), id, standard(2));
  }

  @Test
  void updateAllowsFreeTicketsAndPersistsChanges() {
    long id = createType(eventId, 2);
    String item = path + "/" + id;
    Map<String, Object> update = Map.of("name", "Guest", "price", 0.0, "capacity", 3);

    Response response = request().body(update).when().put(item);

    assertType(json(response, 200), id, update);
    assertType(json(request().get(item), 200), id, update);
  }

  @Test
  void negativePriceAndZeroCapacityAreRejected() {
    Map<String, Object> invalid = Map.of("name", "VIP", "price", -1, "capacity", 0);
    Response response = request().body(invalid).when().post(path);
    assertError(response, 400, "Invalid request", "price", "capacity");
  }

  @Test
  void invalidUpdatePreservesTicketType() {
    long id = createType(eventId, 1);
    String item = path + "/" + id;
    Response response = request().body(standard(0)).when().put(item);

    assertError(response, 400, "Invalid request", "capacity");
    assertType(json(request().get(item), 200), id, standard(1));
  }

  @Test
  void deletedEventCannotListOrCreateTypes() {
    request().delete(EVENTS + "/" + eventId).then().statusCode(204);
    String message = "Event " + eventId + " not found";

    assertError(request().get(path), 404, message);
    assertError(request().body(standard(1)).post(path), 404, message);
  }

  @Test
  void deletedTypeCannotBeReadUpdatedOrDeletedAgain() {
    long id = createType(eventId, 1);
    String item = path + "/" + id;
    String message = "Ticket type " + id + " not found for event " + eventId;

    Response response = request().when().delete(item);

    response.then().statusCode(204);
    assertEquals("", response.asString());
    assertError(request().get(item), 404, message);
    assertError(request().body(standard(2)).put(item), 404, message);
    assertError(request().delete(item), 404, message);
  }

  private void assertType(JsonNode type, long id, Map<String, Object> expected) {
    assertEquals(id, integer(type, "id"));
    assertEquals(eventId, integer(type, "eventId"));
    assertEquals(expected.get("name"), text(type, "name"));
    assertTrue(type.required("price").isNumber(), "price must be numeric");
    assertEquals(expected.get("price"), type.get("price").doubleValue(), "price");
    long capacity = ((Number) expected.get("capacity")).longValue();
    assertEquals(capacity, integer(type, "capacity"), "capacity");
  }
}
