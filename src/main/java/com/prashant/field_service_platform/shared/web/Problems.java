package com.prashant.field_service_platform.shared.web;

import com.prashant.field_service_platform.shared.error.AccountLockedException;
import com.prashant.field_service_platform.shared.error.ApplicationException;
import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.ForbiddenException;
import com.prashant.field_service_platform.shared.error.InvalidRequestException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.error.UnauthenticatedException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

/** Writes a problem+json body from places outside controllers (security and servlet filters). */
public final class Problems {

  private Problems() {}

  /** The HTTP status each kind of application error maps to. */
  public static HttpStatus statusOf(ApplicationException ex) {
    return switch (ex) {
      case NotFoundException _ -> HttpStatus.NOT_FOUND;
      case ConflictException _ -> HttpStatus.CONFLICT;
      case BusinessRuleViolation _ -> HttpStatus.UNPROCESSABLE_CONTENT;
      case ForbiddenException _ -> HttpStatus.FORBIDDEN;
      case UnauthenticatedException _ -> HttpStatus.UNAUTHORIZED;
      case AccountLockedException _ -> HttpStatus.LOCKED;
      case InvalidRequestException _ -> HttpStatus.BAD_REQUEST;
    };
  }

  public static void write(
      JsonMapper mapper,
      HttpServletResponse response,
      HttpStatus status,
      String code,
      String detail)
      throws IOException {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("title", status.getReasonPhrase());
    body.put("status", status.value());
    body.put("detail", detail);
    body.put("code", code);
    body.put("traceId", MDC.get(TraceIdFilter.MDC_KEY));
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    mapper.writeValue(response.getOutputStream(), body);
  }
}
