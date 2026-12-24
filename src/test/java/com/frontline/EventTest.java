package com.frontline;

import static com.frontline.Api.BASE_URL;
import static com.frontline.Api.EVENT;
import static com.frontline.Api.EVENTS;
import static com.frontline.Api.assertError;
import static com.frontline.Api.createEvent;
import static com.frontline.Api.integer;
import static com.frontline.Api.json;
import static com.frontline.Api.request;
import static com.frontline.Api.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import io.restassured.response.Response;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EventTest {
  @Test
  void createdEventCanBeRetrieved() {
    Response response = request().body(EVENT).when().post(EVENTS);

    JsonNode created = json(response, 201);
    long id = integer(created, "id");
    assertTrue(id > 0);
    String path = EVENTS + "/" + id;
    assertEquals(BASE_URL + path, response.header("Location"));
    assertEvent(created, id, EVENT);
    assertEvent(json(request().get(path), 200), id, EVENT);
  }

  @Test
  void listIncludesNewEventAndExcludesDeletedEvent() {
    long id = createEvent();
    long deleted = createEvent();
    request().delete(EVENTS + "/" + deleted).then().statusCode(204);

    JsonNode events = json(request().when().get(EVENTS), 200);

    assertTrue(events.isArray());
    int matches = 0;
    for (JsonNode event : events) {
      long eventId = integer(event, "id");
      assertTrue(!text(event, "name").isBlank(), "Event name is required");
      assertTrue(!text(event, "venue").isBlank(), "Venue is required");
      LocalDateTime.parse(text(event, "startsAt"));
      assertTrue(eventId != deleted, "Deleted event was returned");
      if (eventId == id) {
        assertEvent(event, id, EVENT);
        matches++;
      }
    }
    assertEquals(1, matches, "Expected the created event once");
  }

  @Test
  void updatePersistsAllEventFields() {
    long id = createEvent();
    String path = EVENTS + "/" + id;
    Map<String, String> update =
        Map.of("name", "Jazz", "venue", "Kumasi", "startsAt", "2031-02-02T15:00:30");

    Response response = request().body(update).when().put(path);

    assertEvent(json(response, 200), id, update);
    assertEvent(json(request().get(path), 200), id, update);
  }

  @Test
  void creationRequiresAllEventFields() {
    Response response = request().body(Map.of("name", " ")).when().post(EVENTS);
    assertError(response, 400, "Invalid request", "name", "venue", "startsAt");
  }

  @Test
  void invalidUpdatePreservesEvent() {
    long id = createEvent();
    String path = EVENTS + "/" + id;
    Response response = request().body(Map.of("name", "Jazz")).when().put(path);

    assertError(response, 400, "Invalid request", "venue", "startsAt");
    assertEvent(json(request().get(path), 200), id, EVENT);
  }

  @Test
  void deletedEventCannotBeReadUpdatedOrDeletedAgain() {
    long id = createEvent();
    String path = EVENTS + "/" + id;
    String message = "Event " + id + " not found";

    Response response = request().when().delete(path);

    response.then().statusCode(204);
    assertEquals("", response.asString());
    assertError(request().get(path), 404, message);
    assertError(request().body(EVENT).put(path), 404, message);
    assertError(request().delete(path), 404, message);
  }

  private static void assertEvent(JsonNode event, long id, Map<String, String> expected) {
    assertEquals(id, integer(event, "id"));
    expected.forEach((field, value) -> assertEquals(value, text(event, field), field));
  }
}
