package com.prashant.field_service_platform.shared.web;

/** Texts shared by the controllers' API documentation. */
public final class ApiDocs {

  public static final String BAD_REQUEST =
      "Malformed request or validation failure (`VALIDATION_FAILED`, with `errors[]`)";
  public static final String UNAUTHENTICATED = "Missing or invalid token";
  public static final String FORBIDDEN = "The caller lacks the permission for this operation";
  public static final String NOT_FOUND = "Not found, or outside the caller's branches";
  public static final String CONFLICT = "State conflict, stale `If-Match` version or duplicate";
  public static final String UNPROCESSABLE = "Valid shape, but a business rule refuses it";

  public static final String IDEMPOTENCY_KEY = "Idempotency-Key";
  public static final String IDEMPOTENCY_KEY_HELP =
      "UUID chosen by the client; makes retries safe (same key and body replays the first answer).";
  public static final String IF_MATCH_HELP =
      "The job `version` last seen, quoted (the `ETag` of the last response). A stale value is 409.";

  private ApiDocs() {}
}
