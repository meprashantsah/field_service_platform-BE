package com.prashant.field_service_platform.shared.web;

import com.prashant.field_service_platform.shared.error.InvalidRequestException;

/** The resource version as an HTTP ETag ("3"), and back from an If-Match header. */
public final class Etag {

  private Etag() {}

  public static String of(long version) {
    return "\"" + version + "\"";
  }

  /** Accepts "3", W/"3" or 3. */
  public static long parseIfMatch(String header) {
    String value = header.trim();
    if (value.startsWith("W/")) {
      value = value.substring(2);
    }
    value = value.replace("\"", "");
    try {
      return Long.parseLong(value);
    } catch (NumberFormatException e) {
      throw new InvalidRequestException("INVALID_IF_MATCH", "If-Match must be the job version.");
    }
  }
}
