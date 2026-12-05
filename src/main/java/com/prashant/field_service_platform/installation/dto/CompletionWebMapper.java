package com.prashant.field_service_platform.installation.dto;

import com.prashant.field_service_platform.shared.web.TraceIdFilter;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

/** Turns what a completion did into the HTTP answer: the stored result, or a 409 with it inside. */
public final class CompletionWebMapper {

  private CompletionWebMapper() {}

  public static ResponseEntity<Object> toResponse(CompletionOutcome outcome) {
    ResponseEntity.BodyBuilder response = ResponseEntity.status(outcome.httpStatus());
    if (outcome.replayed()) {
      response.header("Idempotency-Replayed", "true");
    }
    if (!outcome.needsReview()) {
      return response.body(outcome.result());
    }
    String message = outcome.result().message();
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, message == null ? "" : message);
    problem.setTitle(HttpStatus.CONFLICT.getReasonPhrase());
    problem.setProperty("code", "COMPLETION_NEEDS_REVIEW");
    problem.setProperty("traceId", MDC.get(TraceIdFilter.MDC_KEY));
    problem.setProperty("submission", outcome.result());
    return response.contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
  }
}
