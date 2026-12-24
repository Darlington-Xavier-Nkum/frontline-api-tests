package com.frontline;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.time.Instant;
import java.util.Map;

final class Api {
  static final String BASE_URL = System.getProperty("baseUrl", "http://localhost:8080");
  static final String EVENTS = "/api/events";
  static final String START = "2030-05-01T19:30:15";
  static final Map<String, String> EVENT =
      Map.of("name", "Highlife", "venue", "Accra", "startsAt", START);

  private Api() {}

  static RequestSpecification request() {
    HttpClientConfig timeouts =
        HttpClientConfig.httpClientConfig()
            .setParam("http.connection.timeout", 5000)
            .setParam("http.socket.timeout", 10000);
    return given()
        .config(RestAssuredConfig.config().httpClient(timeouts))
        .baseUri(BASE_URL)
        .accept(ContentType.JSON)
        .contentType(ContentType.JSON)
        .filter(OpenApiContract::validate);
  }

  static long createEvent() {
    return integer(json(request().body(EVENT).when().post(EVENTS), 201), "id");
  }

  static String types(long eventId) {
    return EVENTS + "/" + eventId + "/ticket-types";
  }

  static Map<String, Object> standard(int capacity) {
    return Map.of("name", "Standard", "price", 25.5, "capacity", capacity);
  }

  static long createType(long eventId, int capacity) {
    Response response = request().body(standard(capacity)).when().post(types(eventId));
    return integer(json(response, 201), "id");
  }

  static JsonNode json(Response response, int status) {
    response.then().statusCode(status).contentType(ContentType.JSON);
    return response.as(JsonNode.class);
  }

  static String text(JsonNode body, String field) {
    JsonNode value = body.required(field);
    assertTrue(value.isTextual(), field + " must be a string");
    return value.textValue();
  }

  static long integer(JsonNode body, String field) {
    JsonNode value = body.required(field);
    assertTrue(value.isIntegralNumber() && value.canConvertToLong(), field + " must be an integer");
    return value.longValue();
  }

  static void assertError(Response response, int status, String message, String... invalidFields) {
    String reason =
        switch (status) {
          case 400 -> "Bad Request";
          case 404 -> "Not Found";
          case 409 -> "Conflict";
          default -> throw new IllegalArgumentException("Unexpected error status " + status);
        };
    JsonNode body = json(response, status);
    Instant.parse(text(body, "timestamp"));
    assertEquals(status, integer(body, "status"));
    assertEquals(reason, body.required("error").textValue());
    assertEquals(message, body.required("message").textValue());
    JsonNode fields = body.required("fields");
    assertTrue(fields.isObject(), "Expected a field error map");
    assertEquals(invalidFields.length, fields.size(), fields::toString);
    for (String name : invalidFields) {
      JsonNode detail = fields.required(name);
      assertTrue(detail.isTextual() && !detail.textValue().isBlank(), name);
    }
  }
}
