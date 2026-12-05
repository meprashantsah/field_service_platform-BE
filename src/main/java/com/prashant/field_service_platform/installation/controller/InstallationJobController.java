package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.dto.AssignJobRequest;
import com.prashant.field_service_platform.installation.dto.CancelJobRequest;
import com.prashant.field_service_platform.installation.dto.CreateJobRequest;
import com.prashant.field_service_platform.installation.dto.JobQuery;
import com.prashant.field_service_platform.installation.dto.JobResponse;
import com.prashant.field_service_platform.installation.dto.JobSummaryResponse;
import com.prashant.field_service_platform.installation.dto.MyJobsResponse;
import com.prashant.field_service_platform.installation.dto.PendingServiceResponse;
import com.prashant.field_service_platform.installation.dto.RescheduleJobRequest;
import com.prashant.field_service_platform.installation.service.InstallationJobService;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.web.Etag;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Installation jobs: the office's endpoints (changes need the job's current version in If-Match)
 * and the field app's own jobs under {@code /mine}.
 */
@RestController
@RequestMapping("/api/v1/installation-jobs")
@RequiredArgsConstructor
class InstallationJobController implements InstallationJobApi {

  private final InstallationJobService service;

  @Override
  @PostMapping
  @PreAuthorize("hasAuthority('installation:manage')")
  public ResponseEntity<JobResponse> create(@Valid @RequestBody CreateJobRequest request) {
    JobResponse job = service.create(request);
    return ResponseEntity.created(URI.create("/api/v1/installation-jobs/" + job.id()))
        .eTag(Etag.of(job.version()))
        .body(job);
  }

  @Override
  @GetMapping
  @PreAuthorize("hasAuthority('installation:read')")
  public PageResponse<JobResponse> list(JobQuery query) {
    return service.list(query);
  }

  @Override
  @GetMapping("/summary")
  @PreAuthorize("hasAuthority('installation:read')")
  public JobSummaryResponse summary() {
    return service.summary();
  }

  @Override
  @GetMapping("/pending-services")
  @PreAuthorize("hasAuthority('installation:manage')")
  public PageResponse<PendingServiceResponse> pendingServices(
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.pendingServices(page, size);
  }

  @Override
  @GetMapping("/mine")
  @PreAuthorize("hasAuthority('installation:read-assigned')")
  public MyJobsResponse myJobs(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          @Nullable Instant updatedSince,
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.myJobs(updatedSince, page, size);
  }

  @Override
  @GetMapping("/mine/history")
  @PreAuthorize("hasAuthority('installation:read-assigned')")
  public PageResponse<JobResponse> history(
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.history(page, size);
  }

  @Override
  @GetMapping("/{jobId}")
  @PreAuthorize("hasAnyAuthority('installation:read', 'installation:read-assigned')")
  public ResponseEntity<JobResponse> get(@PathVariable UUID jobId) {
    return withEtag(service.get(jobId));
  }

  @Override
  @PostMapping("/{jobId}/assign")
  @PreAuthorize("hasAuthority('installation:manage')")
  public ResponseEntity<JobResponse> assign(
      @PathVariable UUID jobId,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody AssignJobRequest request) {
    return withEtag(service.assign(jobId, Etag.parseIfMatch(ifMatch), request));
  }

  @Override
  @PostMapping("/{jobId}/reschedule")
  @PreAuthorize("hasAuthority('installation:manage')")
  public ResponseEntity<JobResponse> reschedule(
      @PathVariable UUID jobId,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody RescheduleJobRequest request) {
    return withEtag(service.reschedule(jobId, Etag.parseIfMatch(ifMatch), request));
  }

  @Override
  @PostMapping("/{jobId}/cancel")
  @PreAuthorize("hasAuthority('installation:manage')")
  public ResponseEntity<JobResponse> cancel(
      @PathVariable UUID jobId,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody CancelJobRequest request) {
    return withEtag(service.cancel(jobId, Etag.parseIfMatch(ifMatch), request));
  }

  @Override
  @PostMapping("/{jobId}/start")
  @PreAuthorize("hasAuthority('installation:complete')")
  public ResponseEntity<JobResponse> start(@PathVariable UUID jobId) {
    return withEtag(service.start(jobId));
  }

  private static ResponseEntity<JobResponse> withEtag(JobResponse job) {
    return ResponseEntity.ok().eTag(Etag.of(job.version())).body(job);
  }
}
