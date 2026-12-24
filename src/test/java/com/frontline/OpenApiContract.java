package com.frontline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import io.restassured.filter.FilterContext;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.FilterableRequestSpecification;
import io.restassured.specification.FilterableResponseSpecification;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;

final class OpenApiContract {
  private static final JsonNode SPEC = loadSpec();
  private static final JsonSchemaFactory SCHEMAS =
      JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);

  private OpenApiContract() {}

  static Response validate(
      FilterableRequestSpecification request,
      FilterableResponseSpecification expectations,
      FilterContext context) {
    String method = request.getMethod().toLowerCase(Locale.ROOT);
    String path = request.getUserDefinedPath();
    Response response = context.next(request, expectations);
    String operation = request.getMethod() + " " + path + " returned " + response.statusCode();
    JsonNode definition = responses(method, path).path(String.valueOf(response.statusCode()));
    assertFalse(definition.isMissingNode(), operation + " outside the contract");
    if (definition.has("$ref")) {
      definition = SPEC.at(definition.get("$ref").asText().substring(1));
    }

    if (definition.path("headers").has("Location")) {
      String location = response.header("Location");
      assertTrue(location != null && !location.isBlank(), operation + " missing Location");
    }
    if (!definition.has("content")) {
      assertEquals("", response.asString(), operation);
      return response;
    }
    response.then().contentType(ContentType.JSON);
    ObjectNode schema =
        definition.required("content").required("application/json").required("schema").deepCopy();
    // Keep local references resolvable for both single resources and array items.
    schema.set("components", SPEC.required("components"));
    var errors = SCHEMAS.getSchema(schema).validate(response.as(JsonNode.class));
    assertTrue(errors.isEmpty(), () -> operation + " " + errors);
    return response;
  }

  private static JsonNode responses(String method, String path) {
    JsonNode paths = SPEC.required("paths");
    for (var route : paths.properties()) {
      if (path.matches(route.getKey().replaceAll("\\{[^}]+}", "[^/]+"))) {
        return route.getValue().required(method).required("responses");
      }
    }
    throw new AssertionError("Undocumented path " + path);
  }

  private static JsonNode loadSpec() {
    try (var stream = OpenApiContract.class.getResourceAsStream("/openapi.json")) {
      JsonNode spec = new ObjectMapper().readTree(stream);
      // Springdoc omits required lists. Require the baseline response fields, allowing extras.
      JsonNode schemas = spec.required("components").required("schemas");
      var responses =
          List.of(
              "EventResponse", "TicketTypeResponse", "ClaimReceipt", "Availability", "ApiError");
      for (String name : responses) {
        ObjectNode schema = (ObjectNode) schemas.required(name);
        schema.put("type", "object");
        var required = schema.putArray("required");
        schema.required("properties").fieldNames().forEachRemaining(required::add);
      }
      return spec;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
