package com.prashant.field_service_platform.shared.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The API description that is not tied to one endpoint: title, conventions, bearer security and the
 * shape of error responses. Each endpoint is documented on its controller method.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

  private static final String PROBLEM = "Problem";
  private static final String PROBLEM_JSON = "application/problem+json";

  private static final String CONVENTIONS =
      """
      REST API for customers, services, installation jobs and payments. Each operation is described \
      on its controller; this file is exported from the running code (a test fails if they differ).

      **Conventions**
      - Base path `/api/v1`. JSON only. Timestamps are ISO-8601 UTC. Money is a decimal string plus an ISO-4217 currency.
      - Authentication: `Authorization: Bearer <JWT>`. Every endpoint also checks a **permission** and the caller's **branch scope**. \
      A record outside the caller's branches returns **404** (never 403), so IDs cannot be probed.
      - Retryable `POST`s accept an **`Idempotency-Key`** header (UUID). Same key + same body replays the first response \
      (header `Idempotency-Replayed: true`); same key + different body is `422 IDEMPOTENCY_KEY_REUSED`; a concurrent duplicate is `409 REQUEST_IN_PROGRESS`.
      - Concurrency: mutable resources expose `version`; send it back in `If-Match`. A stale version is `409`.
      - Lists are paginated: `page` (0-based), `size` (default 20, max 100). The audit list uses keyset pagination: `cursor` + `size`.
      - Errors use RFC 7807 `application/problem+json` with a stable `code` and a `traceId`.
      - Operations that are designed but not built (editing customers and addresses, service changes, activation, billing) are listed in `docs/api/planned-apis.md`.
      """;

  @Bean
  OpenAPI openApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("Subscription & Field-Service Platform API")
                .version("1.0.0")
                .description(CONVENTIONS)
                .license(new License().name("Proprietary (assignment submission)")))
        .servers(List.of(new Server().url("http://localhost:8080").description("Local")))
        .components(
            new Components()
                .addSecuritySchemes(
                    "bearerAuth",
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
        .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
  }

  /** Every 4xx/5xx response is a problem+json document, whatever the method returns on success. */
  @Bean
  OpenApiCustomizer problemResponses() {
    return openApi -> {
      Schema<?> problem =
          new ObjectSchema()
              .addProperty("type", new StringSchema().format("uri"))
              .addProperty("title", new StringSchema())
              .addProperty("status", new IntegerSchema())
              .addProperty("detail", new StringSchema())
              .addProperty("code", new StringSchema().description("Stable machine-readable code"))
              .addProperty("traceId", new StringSchema())
              .addProperty(
                  "errors",
                  new ArraySchema()
                      .items(
                          new ObjectSchema()
                              .addProperty("field", new StringSchema())
                              .addProperty("message", new StringSchema()))
                      .description("Field errors of a validation failure"));
      openApi.getComponents().addSchemas(PROBLEM, problem);
      Schema<?> ref = new Schema<>().$ref("#/components/schemas/" + PROBLEM);
      openApi
          .getPaths()
          .values()
          .forEach(item ->
              item.readOperations()
                  .forEach(operation ->
                      operation
                          .getResponses()
                          .forEach((code, response) -> useProblemBody(code, response, ref))));
    };
  }

  private static void useProblemBody(String code, ApiResponse response, Schema<?> ref) {
    boolean error = code.startsWith("4") || code.startsWith("5");
    boolean documented =
        response.getContent() != null && response.getContent().containsKey(PROBLEM_JSON);
    if (error && !documented) {
      response.setContent(new Content().addMediaType(PROBLEM_JSON, new MediaType().schema(ref)));
    }
  }
}
