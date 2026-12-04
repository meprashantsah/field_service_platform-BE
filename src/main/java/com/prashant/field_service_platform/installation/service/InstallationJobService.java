package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.customer.AddressView;
import com.prashant.field_service_platform.customer.CustomerFacade;
import com.prashant.field_service_platform.identity.IdentityFacade;
import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.domain.JobAssignment;
import com.prashant.field_service_platform.installation.domain.JobStatus;
import com.prashant.field_service_platform.installation.dto.CreateJobRequest;
import com.prashant.field_service_platform.installation.dto.JobResponse;
import com.prashant.field_service_platform.installation.events.InstallationAssigned;
import com.prashant.field_service_platform.installation.events.InstallationCancelled;
import com.prashant.field_service_platform.installation.repository.InstallationJobRepository;
import com.prashant.field_service_platform.installation.repository.JobAssignmentRepository;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.subscription.ServiceView;
import com.prashant.field_service_platform.subscription.SubscriptionFacade;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The office's use-cases on installation jobs. Every change is checked against the caller's
 * permission in the job's branch, bumps the version, and is audited in the same transaction.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class InstallationJobService {

  static final String ENGINEER_PERMISSION = "installation:complete";

  private final InstallationJobRepository jobs;
  private final JobAssignmentRepository assignments;
  private final SubscriptionFacade subscriptions;
  private final CustomerFacade customers;
  private final IdentityFacade identity;
  private final AuditPort audit;
  private final ApplicationEventPublisher events;
  private final JobMapper mapper;
  private final Clock clock;

  /** Filters for the office list; all are optional and only narrow the caller's branches. */
  public record Filter(
      @Nullable JobStatus status,
      @Nullable UUID engineerId,
      @Nullable Instant scheduledFrom,
      @Nullable Instant scheduledBefore) {}

  public JobResponse create(CreateJobRequest request) {
    CurrentUser user = CurrentUser.current();
    // Reading the service already hides other branches (404); creating also needs manage rights.
    ServiceView service = subscriptions.getService(request.serviceId());
    if (!user.branchesWith(JobSpecs.MANAGE).contains(service.branchId())) {
      throw new NotFoundException("SERVICE_NOT_FOUND", "Service not found.");
    }
    if (!"PENDING".equals(service.status())) {
      throw new BusinessRuleViolation(
          "SERVICE_NOT_PENDING", "Only a service waiting for installation can get a job.");
    }
    AddressView address = customers.getAddress(service.addressId());

    InstallationJob job =
        InstallationJob.schedule(
            jobs.nextJobNumber(),
            service.id(),
            service.customerId(),
            service.branchId(),
            mapper.snapshotOf(address),
            request.scheduledStart(),
            request.scheduledEnd(),
            user.userId(),
            clock.instant());
    try {
      jobs.saveAndFlush(job);
    } catch (DataIntegrityViolationException e) {
      if (isDuplicateJob(e)) {
        throw new ConflictException(
            "JOB_ALREADY_EXISTS", "This service already has an open or completed job.");
      }
      throw e;
    }
    record("installation.job.created", job, Map.of("status", job.getStatus().name()));
    return mapper.toResponse(job);
  }

  @Transactional(readOnly = true)
  public PageResponse<JobResponse> list(Filter filter, PageQuery page) {
    CurrentUser user = CurrentUser.current();
    Specification<InstallationJob> spec =
        JobSpecs.inBranchesWith(user, JobSpecs.READ)
            .and(JobSpecs.hasStatus(filter.status()))
            .and(JobSpecs.assignedTo(filter.engineerId()))
            .and(JobSpecs.scheduledFrom(filter.scheduledFrom()))
            .and(JobSpecs.scheduledBefore(filter.scheduledBefore()));
    // The id breaks ties so pages never repeat or skip a row.
    PageRequest pageable = PageRequest.of(page.page(), page.size(), page.sort().and(Sort.by("id")));
    Page<InstallationJob> result = jobs.findAll(spec, pageable);
    return PageResponse.from(result, mapper::toResponse);
  }

  @Transactional(readOnly = true)
  public JobResponse get(UUID jobId) {
    CurrentUser user = CurrentUser.current();
    return jobs.findOne(JobSpecs.byId(jobId).and(JobSpecs.visibleTo(user)))
        .map(mapper::toResponse)
        .orElseThrow(JobSpecs::notFound);
  }

  public JobResponse assign(UUID jobId, long expectedVersion, UUID engineerId) {
    InstallationJob job = loadForChange(jobId, expectedVersion);
    if (!identity.holdsPermission(engineerId, job.getBranchId(), ENGINEER_PERMISSION)) {
      throw new BusinessRuleViolation(
          "ENGINEER_NOT_IN_BRANCH", "That user is not a field engineer in this job's branch.");
    }
    if (job.getStatus() == JobStatus.ASSIGNED && engineerId.equals(job.getAssignedEngineerId())) {
      return mapper.toResponse(job); // already theirs: nothing to change
    }

    Instant now = clock.instant();
    String before = job.getStatus().name();
    UUID previous = job.assign(engineerId, now);
    // Save the job first so a concurrent change fails on the version check (409), then close the
    // old assignment before opening the new one: the index allows one open assignment per job.
    jobs.saveAndFlush(job);
    closeCurrentAssignment(job, JobAssignment.REASSIGNED, now);
    assignments.save(
        JobAssignment.start(
            job.getId(), job.getBranchId(), engineerId, CurrentUser.current().userId(), now));

    Map<String, Object> summary = new LinkedHashMap<>();
    summary.put("statusBefore", before);
    summary.put("statusAfter", job.getStatus().name());
    summary.put("engineerId", engineerId.toString());
    if (previous != null) {
      summary.put("previousEngineerId", previous.toString());
    }
    record("installation.job.assigned", job, summary);
    events.publishEvent(
        new InstallationAssigned(
            UUID.randomUUID(), job.getId(), job.getBranchId(), engineerId, previous, now));
    return mapper.toResponse(job);
  }

  public JobResponse reschedule(UUID jobId, long expectedVersion, Instant start, Instant end) {
    InstallationJob job = loadForChange(jobId, expectedVersion);
    job.reschedule(start, end, clock.instant());
    jobs.saveAndFlush(job);
    record(
        "installation.job.rescheduled",
        job,
        Map.of("scheduledStart", start.toString(), "scheduledEnd", end.toString()));
    return mapper.toResponse(job);
  }

  public JobResponse cancel(UUID jobId, long expectedVersion, String reason) {
    InstallationJob job = loadForChange(jobId, expectedVersion);
    Instant now = clock.instant();
    String before = job.getStatus().name();
    job.cancel(reason, now);
    jobs.saveAndFlush(job);
    closeCurrentAssignment(job, JobAssignment.JOB_CANCELLED, now);

    record(
        "installation.job.cancelled",
        job,
        Map.of("statusBefore", before, "statusAfter", job.getStatus().name(), "reason", reason));
    events.publishEvent(
        new InstallationCancelled(
            UUID.randomUUID(), job.getId(), job.getServiceId(), job.getBranchId(), now));
    return mapper.toResponse(job);
  }

  /** The job if the caller may manage its branch, and only if they saw its latest version. */
  private InstallationJob loadForChange(UUID jobId, long expectedVersion) {
    CurrentUser user = CurrentUser.current();
    InstallationJob job =
        jobs.findOne(JobSpecs.byId(jobId).and(JobSpecs.inBranchesWith(user, JobSpecs.MANAGE)))
            .orElseThrow(JobSpecs::notFound);
    if (job.getVersion() != expectedVersion) {
      throw new ConflictException(
          "VERSION_CONFLICT", "The job was changed by someone else. Reload it and try again.");
    }
    return job;
  }

  private void closeCurrentAssignment(InstallationJob job, String reason, Instant now) {
    assignments
        .findByJobIdAndUnassignedAtIsNull(job.getId())
        .ifPresent(current -> {
          current.end(reason, now);
          assignments.saveAndFlush(current);
        });
  }

  private void record(String action, InstallationJob job, Map<String, Object> summary) {
    audit.record(
        AuditEntry.builder()
            .action(action)
            .entityType("InstallationJob")
            .entityId(job.getId())
            .branchId(job.getBranchId())
            .summary(summary)
            .build());
  }

  private static boolean isDuplicateJob(DataIntegrityViolationException e) {
    String message = e.getMostSpecificCause().getMessage();
    return message != null && message.contains("uq_job_");
  }
}
