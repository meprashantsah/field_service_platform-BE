package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.domain.SubmissionStatus;
import com.prashant.field_service_platform.installation.dto.CompletionDetail;
import com.prashant.field_service_platform.installation.dto.CompletionRequest;
import com.prashant.field_service_platform.installation.dto.ResolveRequest;
import com.prashant.field_service_platform.installation.service.CompletionService;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.web.TraceIdFilter;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Completing a job (field app) and reviewing parked completions (office). */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class CompletionController {

  private final CompletionService service;

  /**
   * 201 when applied, 200 when this sync id was already stored (Idempotency-Replayed: true), and
   * 409 COMPLETION_NEEDS_REVIEW when the work was kept but could not be applied.
   */
  @PostMapping("/installation-jobs/{jobId}/completions")
  @PreAuthorize("hasAuthority('installation:complete')")
  ResponseEntity<Object> submit(
      @PathVariable UUID jobId, @Valid @RequestBody CompletionRequest request) {
    CompletionService.Outcome outcome = service.submit(jobId, request);
    ResponseEntity.BodyBuilder response = ResponseEntity.status(outcome.httpStatus());
    if (outcome.replayed()) {
      response.header("Idempotency-Replayed", "true");
    }
    if (outcome.needsReview()) {
      ProblemDetail problem =
          ProblemDetail.forStatusAndDetail(
              HttpStatus.CONFLICT,
              outcome.result().message() == null ? "" : outcome.result().message());
      problem.setTitle(HttpStatus.CONFLICT.getReasonPhrase());
      problem.setProperty("code", "COMPLETION_NEEDS_REVIEW");
      problem.setProperty("traceId", MDC.get(TraceIdFilter.MDC_KEY));
      problem.setProperty("submission", outcome.result());
      return response.contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
    return response.body(outcome.result());
  }

  @GetMapping("/installation-jobs/{jobId}/completions")
  @PreAuthorize("hasAuthority('installation:read')")
  PageResponse<CompletionDetail> forJob(
      @PathVariable UUID jobId,
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.listForJob(jobId, PageParams.forCompletions(page, size));
  }

  /** The review queue; {@code status} defaults to NEEDS_REVIEW. */
  @GetMapping("/installation-completions")
  @PreAuthorize("hasAuthority('installation:review')")
  PageResponse<CompletionDetail> queue(
      @RequestParam(defaultValue = "NEEDS_REVIEW") SubmissionStatus status,
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.queue(status, PageParams.forCompletions(page, size));
  }

  @PostMapping("/installation-completions/{submissionId}/resolve")
  @PreAuthorize("hasAuthority('installation:review')")
  CompletionDetail resolve(
      @PathVariable UUID submissionId, @Valid @RequestBody ResolveRequest request) {
    return service.resolve(submissionId, request);
  }
}
