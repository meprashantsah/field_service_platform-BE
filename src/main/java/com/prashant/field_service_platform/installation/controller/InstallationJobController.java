package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.domain.JobStatus;
import com.prashant.field_service_platform.installation.dto.AssignJobRequest;
import com.prashant.field_service_platform.installation.dto.CancelJobRequest;
import com.prashant.field_service_platform.installation.dto.CreateJobRequest;
import com.prashant.field_service_platform.installation.dto.JobResponse;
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

/** Office endpoints. Changes need the job's current version in If-Match. */
@RestController
@RequestMapping("/api/v1/installation-jobs")
@RequiredArgsConstructor
class InstallationJobController {

  private final InstallationJobService service;

  @PostMapping
  @PreAuthorize("hasAuthority('installation:manage')")
  ResponseEntity<JobResponse> create(@Valid @RequestBody CreateJobRequest request) {
    JobResponse job = service.create(request);
    return ResponseEntity.created(URI.create("/api/v1/installation-jobs/" + job.id()))
        .eTag(Etag.of(job.version()))
        .body(job);
  }

  @GetMapping
  @PreAuthorize("hasAuthority('installation:read')")
  PageResponse<JobResponse> list(
      @RequestParam(required = false) @Nullable JobStatus status,
      @RequestParam(required = false) @Nullable UUID engineerId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          @Nullable Instant scheduledFrom,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          @Nullable Instant scheduledTo,
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size,
      @RequestParam(required = false) @Nullable String sort,
      @RequestParam(defaultValue = "false") boolean desc) {
    return service.list(
        new InstallationJobService.Filter(status, engineerId, scheduledFrom, scheduledTo),
        PageParams.forJobs(page, size, sort, desc));
  }

  @GetMapping("/{jobId}")
  @PreAuthorize("hasAnyAuthority('installation:read', 'installation:read-assigned')")
  ResponseEntity<JobResponse> get(@PathVariable UUID jobId) {
    return withEtag(service.get(jobId));
  }

  @PostMapping("/{jobId}/assign")
  @PreAuthorize("hasAuthority('installation:manage')")
  ResponseEntity<JobResponse> assign(
      @PathVariable UUID jobId,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody AssignJobRequest request) {
    return withEtag(service.assign(jobId, Etag.parseIfMatch(ifMatch), request.engineerId()));
  }

  @PostMapping("/{jobId}/reschedule")
  @PreAuthorize("hasAuthority('installation:manage')")
  ResponseEntity<JobResponse> reschedule(
      @PathVariable UUID jobId,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody RescheduleJobRequest request) {
    return withEtag(
        service.reschedule(
            jobId, Etag.parseIfMatch(ifMatch), request.scheduledStart(), request.scheduledEnd()));
  }

  @PostMapping("/{jobId}/cancel")
  @PreAuthorize("hasAuthority('installation:manage')")
  ResponseEntity<JobResponse> cancel(
      @PathVariable UUID jobId,
      @RequestHeader("If-Match") String ifMatch,
      @Valid @RequestBody CancelJobRequest request) {
    return withEtag(service.cancel(jobId, Etag.parseIfMatch(ifMatch), request.reason()));
  }

  private static ResponseEntity<JobResponse> withEtag(JobResponse job) {
    return ResponseEntity.ok().eTag(Etag.of(job.version())).body(job);
  }
}
