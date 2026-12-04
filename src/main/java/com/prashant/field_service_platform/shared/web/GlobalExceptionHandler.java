package com.prashant.field_service_platform.shared.web;

import com.prashant.field_service_platform.shared.error.AccountLockedException;
import com.prashant.field_service_platform.shared.error.ApplicationException;
import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.ForbiddenException;
import com.prashant.field_service_platform.shared.error.InvalidRequestException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.error.UnauthenticatedException;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The one place that turns exceptions into RFC 7807 {@code application/problem+json}.
 *
 * <p>Every response carries a stable {@code code}, the {@code traceId}, and for validation problems
 * an {@code errors} list. Unexpected failures are logged here and reported generically: no stack
 * traces, SQL or class names ever reach the client.
 */
@Slf4j
@RestControllerAdvice
class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  static final String VALIDATION_FAILED = "VALIDATION_FAILED";
  static final String MALFORMED_REQUEST = "MALFORMED_REQUEST";
  static final String VERSION_CONFLICT = "VERSION_CONFLICT";
  static final String INTERNAL_ERROR = "INTERNAL_ERROR";

  @ExceptionHandler(ApplicationException.class)
  ResponseEntity<Object> handleApplication(ApplicationException ex, WebRequest request) {
    HttpStatus status =
        switch (ex) {
          case NotFoundException _ -> HttpStatus.NOT_FOUND;
          case ConflictException _ -> HttpStatus.CONFLICT;
          case BusinessRuleViolation _ -> HttpStatus.UNPROCESSABLE_CONTENT;
          case ForbiddenException _ -> HttpStatus.FORBIDDEN;
          case UnauthenticatedException _ -> HttpStatus.UNAUTHORIZED;
          case AccountLockedException _ -> HttpStatus.LOCKED;
          case InvalidRequestException _ -> HttpStatus.BAD_REQUEST;
        };
    log.info("Request rejected: {} ({})", ex.getCode(), status.value());
    return problem(status, ex.getCode(), ex.getMessage(), List.of(), request);
  }

  /** Thrown by {@code @PreAuthorize} inside controllers, so it reaches us instead of the filter. */
  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<Object> handleAccessDenied(AccessDeniedException ex, WebRequest request) {
    return problem(
        HttpStatus.FORBIDDEN,
        "ACCESS_DENIED",
        "You are not allowed to perform this action.",
        List.of(),
        request);
  }

  @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
  ResponseEntity<Object> handleOptimisticLock(
      ObjectOptimisticLockingFailureException ex, WebRequest request) {
    return problem(
        HttpStatus.CONFLICT,
        VERSION_CONFLICT,
        "The record was changed by someone else. Reload it and try again.",
        List.of(),
        request);
  }

  @ExceptionHandler(ConstraintViolationException.class)
  ResponseEntity<Object> handleConstraintViolation(
      ConstraintViolationException ex, WebRequest request) {
    List<FieldViolation> errors =
        ex.getConstraintViolations().stream()
            .map(v -> new FieldViolation(v.getPropertyPath().toString(), v.getMessage()))
            .toList();
    return problem(
        HttpStatus.BAD_REQUEST, VALIDATION_FAILED, "Request validation failed.", errors, request);
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
    log.error("Unhandled exception", ex);
    return problem(
        HttpStatus.INTERNAL_SERVER_ERROR,
        INTERNAL_ERROR,
        "An unexpected error occurred. Quote the traceId when contacting support.",
        List.of(),
        request);
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldViolation> errors =
        ex.getBindingResult().getAllErrors().stream()
            .map(error ->
                new FieldViolation(
                    error instanceof FieldError fe ? fe.getField() : error.getObjectName(),
                    messageOf(error)))
            .toList();
    return problem(
        HttpStatus.BAD_REQUEST, VALIDATION_FAILED, "Request validation failed.", errors, request);
  }

  @Override
  protected ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldViolation> errors =
        ex.getParameterValidationResults().stream()
            .flatMap(result ->
                result.getResolvableErrors().stream()
                    .map(error ->
                        new FieldViolation(
                            error instanceof FieldError fe
                                ? fe.getField()
                                : String.valueOf(result.getMethodParameter().getParameterName()),
                            messageOf(error))))
            .toList();
    return problem(
        HttpStatus.BAD_REQUEST, VALIDATION_FAILED, "Request validation failed.", errors, request);
  }

  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return problem(
        HttpStatus.BAD_REQUEST,
        MALFORMED_REQUEST,
        "The request body is missing or malformed.",
        List.of(),
        request);
  }

  /** Spring MVC's own exceptions (404, 405, 415, ...) get the same shape and a code. */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    ResponseEntity<Object> response =
        super.handleExceptionInternal(ex, body, headers, statusCode, request);
    if (response != null && response.getBody() instanceof ProblemDetail detail) {
      decorate(detail, codeFor(statusCode), List.of());
    }
    return response;
  }

  private ResponseEntity<Object> problem(
      HttpStatus status,
      String code,
      String detail,
      List<FieldViolation> errors,
      WebRequest request) {
    ProblemDetail body = ProblemDetail.forStatusAndDetail(status, detail);
    body.setTitle(status.getReasonPhrase());
    decorate(body, code, errors);
    return super.handleExceptionInternal(
        new IllegalStateException(code), body, new HttpHeaders(), status, request);
  }

  private static void decorate(ProblemDetail detail, String code, List<FieldViolation> errors) {
    detail.setProperty("code", code);
    detail.setProperty("traceId", MDC.get(TraceIdFilter.MDC_KEY));
    if (!errors.isEmpty()) {
      detail.setProperty("errors", errors);
    }
  }

  private static String codeFor(HttpStatusCode status) {
    return switch (status.value()) {
      case 404 -> "NOT_FOUND";
      case 405 -> "METHOD_NOT_ALLOWED";
      case 406 -> "NOT_ACCEPTABLE";
      case 415 -> "UNSUPPORTED_MEDIA_TYPE";
      default -> status.is5xxServerError() ? INTERNAL_ERROR : "REQUEST_REJECTED";
    };
  }

  private static String messageOf(MessageSourceResolvable error) {
    String message = error.getDefaultMessage();
    return message != null ? message : "invalid value";
  }
}
