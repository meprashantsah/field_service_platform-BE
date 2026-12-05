package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.dto.BatchCompletionRequest;
import com.prashant.field_service_platform.installation.dto.BatchCompletionResponse;
import com.prashant.field_service_platform.installation.dto.CompletionDetail;
import com.prashant.field_service_platform.installation.dto.CompletionRequest;
import com.prashant.field_service_platform.installation.dto.CompletionWebMapper;
import com.prashant.field_service_platform.installation.dto.ResolveRequest;
import com.prashant.field_service_platform.installation.enums.SubmissionStatus;
import com.prashant.field_service_platform.installation.service.CompletionService;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Completing a job (field app, one or a batch) and reviewing parked completions (office). */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
class CompletionController implements CompletionApi {

  private final CompletionService service;

  @Override
  @PostMapping("/installation-jobs/{jobId}/completions")
  @PreAuthorize("hasAuthority('installation:complete')")
  public ResponseEntity<Object> submit(
      @PathVariable UUID jobId, @Valid @RequestBody CompletionRequest request) {
    return CompletionWebMapper.toResponse(service.submit(jobId, request));
  }

  @Override
  @PostMapping("/installation-completions/batch")
  @PreAuthorize("hasAuthority('installation:complete')")
  public ResponseEntity<BatchCompletionResponse> submitBatch(
      @Valid @RequestBody BatchCompletionRequest request) {
    return ResponseEntity.status(HttpStatus.MULTI_STATUS).body(service.submitBatch(request));
  }

  @Override
  @GetMapping("/installation-jobs/{jobId}/completions")
  @PreAuthorize("hasAuthority('installation:read')")
  public PageResponse<CompletionDetail> forJob(
      @PathVariable UUID jobId,
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.listForJob(jobId, page, size);
  }

  @Override
  @GetMapping("/installation-completions")
  @PreAuthorize("hasAuthority('installation:review')")
  public PageResponse<CompletionDetail> queue(
      @RequestParam(defaultValue = "NEEDS_REVIEW") SubmissionStatus status,
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.queue(status, page, size);
  }

  @Override
  @PostMapping("/installation-completions/{submissionId}/resolve")
  @PreAuthorize("hasAuthority('installation:review')")
  public CompletionDetail resolve(
      @PathVariable UUID submissionId, @Valid @RequestBody ResolveRequest request) {
    return service.resolve(submissionId, request);
  }
}
