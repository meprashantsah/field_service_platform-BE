package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.customer.facade.AddressView;
import com.prashant.field_service_platform.customer.facade.CustomerFacade;
import com.prashant.field_service_platform.customer.facade.CustomerView;
import com.prashant.field_service_platform.identity.facade.IdentityFacade;
import com.prashant.field_service_platform.installation.domain.CompletionSubmission;
import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.domain.JobAssignment;
import com.prashant.field_service_platform.installation.dto.AssignJobRequest;
import com.prashant.field_service_platform.installation.dto.CancelJobRequest;
import com.prashant.field_service_platform.installation.dto.CreateJobRequest;
import com.prashant.field_service_platform.installation.dto.JobQuery;
import com.prashant.field_service_platform.installation.dto.JobResponse;
import com.prashant.field_service_platform.installation.dto.JobSummaryResponse;
import com.prashant.field_service_platform.installation.dto.MyJobsResponse;
import com.prashant.field_service_platform.installation.dto.PendingServiceResponse;
import com.prashant.field_service_platform.installation.dto.RescheduleJobRequest;
import com.prashant.field_service_platform.installation.enums.JobStatus;
import com.prashant.field_service_platform.installation.enums.SubmissionStatus;
import com.prashant.field_service_platform.installation.events.InstallationAssigned;
import com.prashant.field_service_platform.installation.events.InstallationCancelled;
import com.prashant.field_service_platform.installation.facade.InstallationFacade;
import com.prashant.field_service_platform.installation.facade.JobStatusView;
import com.prashant.field_service_platform.installation.repository.CompletionSubmissionRepository;
import com.prashant.field_service_platform.installation.repository.InstallationJobRepository;
import com.prashant.field_service_platform.installation.repository.JobAssignmentRepository;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.BranchScopeSpecification;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.subscription.facade.ServiceView;
import com.prashant.field_service_platform.subscription.facade.SubscriptionFacade;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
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
 * Installation jobs: the office's use-cases, the field engineer's own jobs, and the facade other
 * modules use. Every change is checked against the caller's permission in the job's branch, bumps
 * the version, and is audited in the same transaction.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class InstallationJobService implements InstallationFacade {

  private static final String ENGINEER_PERMISSION = "installation:complete";

  // A change can commit just after a pull starts. Backing serverTime up a little means the next
  // pull sees it too; getting a job twice is harmless because the app stores jobs by id.
  private static final Duration OVERLAP = Duration.ofSeconds(5);

  private final InstallationJobRepository jobs;
  private final JobAssignmentRepository assignments;
  private final SubscriptionFacade subscriptions;
  private final CustomerFacade customers;
  private final IdentityFacade identity;
  private final AuditPort audit;
  private final ApplicationEventPublisher events;
  private final JobMapper mapper;
  private final JobDetails details;
  private final CompletionSubmissionRepository submissions;
  private final Clock clock;

  private static final Set<String> JOB_SORTS =
      Set.of("createdAt", "scheduledStart", "status", "jobNumber");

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
    return respond(job);
  }

  @Transactional(readOnly = true)
  public PageResponse<JobResponse> list(JobQuery query) {
    PageQuery page =
        PageQuery.parse(
            query.page(),
            query.size(),
            query.sort(),
            Boolean.TRUE.equals(query.desc()),
            JOB_SORTS,
            Sort.by(Sort.Direction.DESC, "createdAt"));
    CurrentUser user = CurrentUser.current();
    Specification<InstallationJob> spec =
        JobSpecs.inBranchesWith(user, JobSpecs.READ)
            .and(JobSpecs.hasStatus(query.status()))
            .and(JobSpecs.assignedTo(query.engineerId()))
            .and(JobSpecs.forCustomer(query.customerId()))
            .and(JobSpecs.scheduledFrom(query.scheduledFrom()))
            .and(JobSpecs.scheduledBefore(query.scheduledTo()));
    // The id breaks ties so pages never repeat or skip a row.
    PageRequest pageable = PageRequest.of(page.page(), page.size(), page.sort().and(Sort.by("id")));
    Page<InstallationJob> result = jobs.findAll(spec, pageable);
    JobDetails.Lookup lookup = details.of(result.getContent(), List.of());
    return PageResponse.from(result, job -> mapper.toResponse(job, lookup));
  }

  @Transactional(readOnly = true)
  public JobResponse get(UUID jobId) {
    CurrentUser user = CurrentUser.current();
    return jobs.findOne(JobSpecs.byId(jobId).and(JobSpecs.visibleTo(user)))
        .map(this::respond)
        .orElseThrow(JobSpecs::notFound);
  }

  /** Counters for the office home, in the caller's branches. */
  @Transactional(readOnly = true)
  public JobSummaryResponse summary() {
    CurrentUser user = CurrentUser.current();
    Specification<InstallationJob> mine = JobSpecs.inBranchesWith(user, JobSpecs.READ);
    ToLongFunction<JobStatus> count = status -> jobs.count(mine.and(JobSpecs.hasStatus(status)));
    // A pending service has at most one job that is not cancelled (the one-open-job rule), so the
    // services still waiting are the pending ones minus those jobs.
    long pending =
        subscriptions.findServices("PENDING", new PageQuery(0, 1, Sort.unsorted())).totalItems();
    long withJob = jobs.count(mine.and(JobSpecs.notCancelled()));
    long toReview =
        submissions.count(
            BranchScopeSpecification.<CompletionSubmission>inBranches(
                    user.branchesWith(JobSpecs.REVIEW))
                .and((root, query, builder) ->
                    builder.equal(root.get("status"), SubmissionStatus.NEEDS_REVIEW)));
    return new JobSummaryResponse(
        Math.max(0, pending - withJob),
        count.applyAsLong(JobStatus.SCHEDULED),
        count.applyAsLong(JobStatus.ASSIGNED),
        count.applyAsLong(JobStatus.IN_PROGRESS),
        count.applyAsLong(JobStatus.COMPLETED),
        count.applyAsLong(JobStatus.CANCELLED),
        toReview);
  }

  /** Services still waiting for installation, with what the office needs to schedule them. */
  @Transactional(readOnly = true)
  public PageResponse<PendingServiceResponse> pendingServices(
      @Nullable Integer pageNumber, @Nullable Integer size) {
    PageQuery page = PageQuery.parse(pageNumber, size, Sort.by("serviceNumber"));
    PageResponse<ServiceView> services = subscriptions.findServices("PENDING", page);
    List<ServiceView> items = services.items();
    Map<UUID, CustomerView> owners =
        customers
            .getCustomers(items.stream().map(ServiceView::customerId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(CustomerView::id, Function.identity()));
    Map<UUID, AddressView> addresses =
        customers
            .getAddresses(items.stream().map(ServiceView::addressId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(AddressView::id, Function.identity()));
    Set<UUID> withJob =
        items.isEmpty()
            ? Set.of()
            : jobs.findServiceIdsWithJob(items.stream().map(ServiceView::id).toList());

    List<PendingServiceResponse> rows =
        items.stream()
            .map(s ->
                pendingRow(s, owners.get(s.customerId()), addresses.get(s.addressId()), withJob))
            .toList();
    return new PageResponse<>(
        rows, services.page(), services.size(), services.totalItems(), services.totalPages());
  }

  private static PendingServiceResponse pendingRow(
      ServiceView s, @Nullable CustomerView owner, @Nullable AddressView a, Set<UUID> withJob) {
    return new PendingServiceResponse(
        s.id(),
        s.serviceNumber(),
        s.branchId(),
        s.customerId(),
        owner == null ? "—" : owner.fullName(),
        owner == null ? null : owner.phone(),
        s.planName(),
        s.priceAmount().setScale(2, RoundingMode.HALF_UP).toPlainString(),
        s.currency(),
        s.billingPeriod(),
        s.paymentRequired(),
        a == null
            ? null
            : new PendingServiceResponse.Address(
                a.label(),
                a.line1(),
                a.line2(),
                a.city(),
                a.state(),
                a.postalCode(),
                a.accessNotes()),
        withJob.contains(s.id()));
  }

  // ---------------------------------------------------------------- the field engineer's jobs

  /**
   * The engineer's finished jobs, newest first: completed ones in full, cancelled ones as bare
   * entries (no address), like in the pull. Read online; the device does not store them.
   */
  @Transactional(readOnly = true)
  public PageResponse<JobResponse> history(@Nullable Integer pageNumber, @Nullable Integer size) {
    CurrentUser user = CurrentUser.current();
    PageQuery paging =
        PageQuery.parse(
            pageNumber, size, Sort.by(Sort.Direction.DESC, "updatedAt").and(Sort.by("id")));
    Page<InstallationJob> result =
        jobs.findActiveFor(
            user.userId(),
            user.branchesWith(JobSpecs.READ_ASSIGNED),
            EnumSet.of(JobStatus.COMPLETED, JobStatus.CANCELLED),
            PageRequest.of(paging.page(), paging.size(), paging.sort()));
    return PageResponse.from(result, job -> mapper.toMyJob(job, user.userId()));
  }

  /**
   * With no {@code updatedSince} (first pull) returns the jobs still to do. With it, returns what
   * changed since then, cancelled or reassigned jobs included as tombstones.
   */
  @Transactional(readOnly = true)
  public MyJobsResponse myJobs(
      @Nullable Instant updatedSince, @Nullable Integer pageNumber, @Nullable Integer size) {
    PageQuery paging = PageQuery.parse(pageNumber, size, Sort.by("updatedAt", "id"));
    CurrentUser user = CurrentUser.current();
    Set<UUID> branches = user.branchesWith(JobSpecs.READ_ASSIGNED);
    Instant serverTime = clock.instant().minus(OVERLAP);

    PageRequest pageable = PageRequest.of(paging.page(), paging.size(), paging.sort());
    Page<InstallationJob> result =
        updatedSince == null
            ? jobs.findActiveFor(
                user.userId(),
                branches,
                EnumSet.of(JobStatus.ASSIGNED, JobStatus.IN_PROGRESS),
                pageable)
            : jobs.findChangedFor(
                user.userId(),
                branches,
                updatedSince,
                assignments.findJobIdsUnassignedSince(user.userId(), updatedSince),
                pageable);

    List<JobResponse> items =
        result.getContent().stream().map(job -> mapper.toMyJob(job, user.userId())).toList();
    return new MyJobsResponse(
        serverTime,
        items,
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }

  // ---------------------------------------------------------------- facade for other modules

  @Override
  @Transactional(readOnly = true)
  public Optional<JobStatusView> findJobForService(UUID serviceId) {
    CurrentUser user = CurrentUser.current();
    return jobs
        .findAll(
            JobSpecs.forService(serviceId)
                .and(JobSpecs.notCancelled())
                .and(JobSpecs.inBranchesWith(user, JobSpecs.READ)),
            PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "createdAt")))
        .stream()
        .findFirst()
        .map(job -> new JobStatusView(job.getId(), job.getJobNumber(), job.getStatus().name()));
  }

  private JobResponse respond(InstallationJob job) {
    return mapper.toResponse(job, details.of(List.of(job), List.of()));
  }

  public JobResponse assign(UUID jobId, long expectedVersion, AssignJobRequest request) {
    UUID engineerId = request.engineerId();
    InstallationJob job = loadForChange(jobId, expectedVersion);
    if (!identity.holdsPermission(engineerId, job.getBranchId(), ENGINEER_PERMISSION)) {
      throw new BusinessRuleViolation(
          "ENGINEER_NOT_IN_BRANCH", "That user is not a field engineer in this job's branch.");
    }
    if (job.getStatus() == JobStatus.ASSIGNED && engineerId.equals(job.getAssignedEngineerId())) {
      return respond(job); // already theirs: nothing to change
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
    return respond(job);
  }

  public JobResponse reschedule(UUID jobId, long expectedVersion, RescheduleJobRequest request) {
    Instant start = request.scheduledStart();
    Instant end = request.scheduledEnd();
    InstallationJob job = loadForChange(jobId, expectedVersion);
    job.reschedule(start, end, clock.instant());
    jobs.saveAndFlush(job);
    record(
        "installation.job.rescheduled",
        job,
        Map.of("scheduledStart", start.toString(), "scheduledEnd", end.toString()));
    return respond(job);
  }

  public JobResponse cancel(UUID jobId, long expectedVersion, CancelJobRequest request) {
    String reason = request.reason();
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
    return respond(job);
  }

  /**
   * The assigned engineer begins the visit. Anyone else sees 404. Starting a job that is already
   * started changes nothing, so a retry is safe.
   */
  public JobResponse start(UUID jobId) {
    CurrentUser user = CurrentUser.current();
    InstallationJob job =
        jobs.findOne(JobSpecs.byId(jobId).and(JobSpecs.workableBy(user)))
            .orElseThrow(JobSpecs::notFound);
    if (job.getStatus() == JobStatus.IN_PROGRESS) {
      return mapper.toResponse(job);
    }
    String before = job.getStatus().name();
    job.start(clock.instant());
    jobs.saveAndFlush(job);
    record(
        "installation.job.started",
        job,
        Map.of("statusBefore", before, "statusAfter", job.getStatus().name()));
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
    Map<String, Object> named = new LinkedHashMap<>(summary);
    named.put("jobNumber", job.getJobNumber()); // so the audit log can say which job
    audit.record(
        AuditEntry.builder()
            .action(action)
            .entityType("InstallationJob")
            .entityId(job.getId())
            .branchId(job.getBranchId())
            .summary(named)
            .build());
  }

  private static boolean isDuplicateJob(DataIntegrityViolationException e) {
    String message = e.getMostSpecificCause().getMessage();
    return message != null && message.contains("uq_job_");
  }
}
