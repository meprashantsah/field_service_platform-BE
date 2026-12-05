package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.installation.domain.CompletionSubmission;
import com.prashant.field_service_platform.installation.domain.InstallationDevice;
import com.prashant.field_service_platform.installation.domain.InstallationEvidence;
import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.domain.InstallationMaterial;
import com.prashant.field_service_platform.installation.dto.BatchCompletionRequest;
import com.prashant.field_service_platform.installation.dto.BatchCompletionResponse;
import com.prashant.field_service_platform.installation.dto.CompletionDetail;
import com.prashant.field_service_platform.installation.dto.CompletionOutcome;
import com.prashant.field_service_platform.installation.dto.CompletionRequest;
import com.prashant.field_service_platform.installation.dto.CompletionResponse;
import com.prashant.field_service_platform.installation.dto.ResolveRequest;
import com.prashant.field_service_platform.installation.enums.ConflictReason;
import com.prashant.field_service_platform.installation.enums.SubmissionStatus;
import com.prashant.field_service_platform.installation.events.InstallationCompleted;
import com.prashant.field_service_platform.installation.events.InstallationNeedsReview;
import com.prashant.field_service_platform.installation.repository.CompletionSubmissionRepository;
import com.prashant.field_service_platform.installation.repository.InstallationDeviceRepository;
import com.prashant.field_service_platform.installation.repository.InstallationEvidenceRepository;
import com.prashant.field_service_platform.installation.repository.InstallationJobRepository;
import com.prashant.field_service_platform.installation.repository.InstallationMaterialRepository;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.error.ApplicationException;
import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.BranchScopeSpecification;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.shared.web.Problems;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Completing a job, online or after being offline. Everything for one submission happens in one
 * transaction that first takes the job's row lock, so two submissions for one job (a retry, or two
 * engineers) line up and the second always sees what the first did. A submission that cannot be
 * applied is still stored, as NEEDS_REVIEW, and the office decides.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class CompletionService {

  // Oldest first, so the review queue is worked in the order things arrived.
  private static final Sort OLDEST_FIRST = Sort.by("receivedAt");

  private final InstallationJobRepository jobs;
  private final CompletionSubmissionRepository submissions;
  private final InstallationDeviceRepository devices;
  private final InstallationMaterialRepository materials;
  private final InstallationEvidenceRepository evidence;
  private final JobAccess access;
  private final CompletionMapper mapper;
  private final AuditPort audit;
  private final ApplicationEventPublisher events;
  private final JsonMapper json;
  private final TransactionTemplate tx;
  private final Clock clock;

  public CompletionOutcome submit(UUID jobId, CompletionRequest request) {
    CurrentUser user = CurrentUser.current();
    access.requireEngineerOn(jobId, user);
    String requestHash = hashOf(request);

    // The lock comes first: a concurrent duplicate waits here and then finds the stored row.
    InstallationJob job = jobs.lockById(jobId).orElseThrow(JobSpecs::notFound);
    Optional<CompletionSubmission> existing =
        submissions.findByJobIdAndSyncId(jobId, request.syncId());
    if (existing.isPresent()) {
      return replay(existing.get(), user, requestHash);
    }

    requireUniqueSerials(request);
    List<InstallationEvidence> files = claimEvidence(jobId, user.userId(), request.evidenceIds());

    Instant now = clock.instant();
    ConflictReason blocker = job.completionBlocker(user.userId(), request.baseVersion());
    CompletionSubmission submission =
        CompletionSubmission.received(
            job,
            user.userId(),
            request.syncId(),
            request.baseVersion(),
            request.completedAtClient(),
            request.notes(),
            requestHash,
            blocker,
            now);
    submissions.saveAndFlush(submission);
    saveWork(submission.getId(), request, now);
    files.forEach(file -> file.linkTo(submission.getId()));

    if (blocker == null) {
      job.complete(now);
      jobs.saveAndFlush(job);
      events.publishEvent(completedEvent(job, submission, now));
    } else {
      events.publishEvent(
          new InstallationNeedsReview(
              UUID.randomUUID(),
              job.getId(),
              job.getBranchId(),
              submission.getId(),
              blocker.name(),
              now));
    }

    CompletionResponse result = mapper.toResponse(submission, job);
    submission.recordResult(json.writeValueAsString(result));
    record(
        blocker == null
            ? "installation.completion.applied"
            : "installation.completion.needs-review",
        submission,
        summary(submission, job, "jobVersion", job.getVersion()));
    return new CompletionOutcome(result, false);
  }

  /**
   * The field app's catch-up call after being offline. Runs each completion as its own transaction,
   * in order, so one bad item never blocks the others. Deliberately not in a transaction of its
   * own: a failure rolls back only that item.
   */
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public BatchCompletionResponse submitBatch(BatchCompletionRequest request) {
    List<BatchCompletionResponse.Item> results = new ArrayList<>();
    for (BatchCompletionRequest.Item item : request.items()) {
      results.add(submitOne(item));
    }
    return new BatchCompletionResponse(results);
  }

  private BatchCompletionResponse.Item submitOne(BatchCompletionRequest.Item item) {
    try {
      CompletionOutcome outcome =
          Objects.requireNonNull(tx.execute(status -> submit(item.jobId(), item.completion())));
      return new BatchCompletionResponse.Item(
          item.jobId(),
          item.completion().syncId(),
          outcome.httpStatus().value(),
          outcome.result(),
          outcome.needsReview() ? "COMPLETION_NEEDS_REVIEW" : null,
          null);
    } catch (ApplicationException e) {
      return new BatchCompletionResponse.Item(
          item.jobId(),
          item.completion().syncId(),
          Problems.statusOf(e).value(),
          null,
          e.getCode(),
          e.getMessage());
    }
  }

  /**
   * The office decides a parked submission: approve applies it if the job still can be completed.
   */
  public CompletionDetail resolve(UUID submissionId, ResolveRequest request) {
    CurrentUser user = CurrentUser.current();
    CompletionSubmission submission =
        submissions
            .findById(submissionId)
            .filter(s -> user.branchesWith(JobSpecs.REVIEW).contains(s.getBranchId()))
            .orElseThrow(
                () -> new NotFoundException("SUBMISSION_NOT_FOUND", "Submission not found."));
    InstallationJob job = jobs.lockById(submission.getJobId()).orElseThrow(JobSpecs::notFound);

    Instant now = clock.instant();
    String statusBefore = submission.getStatus().name();
    if (request.decision() == ResolveRequest.Decision.APPROVE) {
      if (submission.getStatus() == SubmissionStatus.NEEDS_REVIEW && !job.canBeCompleted()) {
        throw new ConflictException(
            "SUBMISSION_NOT_REVIEWABLE",
            "The job is " + job.getStatus() + " and can no longer be completed. Reject instead.");
      }
      submission.approve(user.userId(), request.note(), now);
      job.complete(now);
      jobs.saveAndFlush(job);
      events.publishEvent(completedEvent(job, submission, now));
    } else {
      submission.reject(user.userId(), request.note(), now);
    }
    submissions.saveAndFlush(submission);

    Map<String, Object> summary = summary(submission, job, "statusBefore", statusBefore);
    summary.put("decision", request.decision().name());
    record(
        "installation.completion." + request.decision().name().toLowerCase(Locale.ROOT),
        submission,
        summary);
    return mapper.toDetails(List.of(submission)).getFirst();
  }

  @Transactional(readOnly = true)
  public PageResponse<CompletionDetail> listForJob(
      UUID jobId, @Nullable Integer pageNumber, @Nullable Integer size) {
    PageQuery page = PageQuery.parse(pageNumber, size, OLDEST_FIRST);
    access.requireOfficeRead(jobId, CurrentUser.current());
    return page(
        Specification.<CompletionSubmission>where(
            (root, query, builder) -> builder.equal(root.get("jobId"), jobId)),
        page);
  }

  /** The review queue: submissions in the caller's review branches, oldest first. */
  @Transactional(readOnly = true)
  public PageResponse<CompletionDetail> queue(
      SubmissionStatus status, @Nullable Integer pageNumber, @Nullable Integer size) {
    PageQuery page = PageQuery.parse(pageNumber, size, OLDEST_FIRST);
    CurrentUser user = CurrentUser.current();
    Specification<CompletionSubmission> spec =
        BranchScopeSpecification.<CompletionSubmission>inBranches(
                user.branchesWith(JobSpecs.REVIEW))
            .and((root, query, builder) -> builder.equal(root.get("status"), status));
    return page(spec, page);
  }

  private PageResponse<CompletionDetail> page(
      Specification<CompletionSubmission> spec, PageQuery page) {
    // The id breaks ties so pages never repeat or skip a row.
    PageRequest pageable = PageRequest.of(page.page(), page.size(), page.sort().and(Sort.by("id")));
    Page<CompletionSubmission> result = submissions.findAll(spec, pageable);
    List<CompletionDetail> items = mapper.toDetails(result.getContent());
    return new PageResponse<>(
        items,
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }

  private CompletionOutcome replay(
      CompletionSubmission stored, CurrentUser user, String requestHash) {
    if (!stored.getEngineerId().equals(user.userId())
        || !stored.getRequestHash().equals(requestHash)
        || stored.getResultSnapshot() == null) {
      throw new ConflictException(
          "SYNC_ID_REUSED", "This sync id was already used for a different completion.");
    }
    return new CompletionOutcome(
        json.readValue(stored.getResultSnapshot(), CompletionResponse.class), true);
  }

  private static void requireUniqueSerials(CompletionRequest request) {
    var seen = new HashSet<String>();
    for (CompletionRequest.Device device : request.devices()) {
      if (!seen.add(device.serialNumber())) {
        throw new BusinessRuleViolation(
            "DUPLICATE_SERIAL", "Serial number " + device.serialNumber() + " is listed twice.");
      }
    }
  }

  /** The files must be confirmed uploads of this engineer for this job and not yet used. */
  private List<InstallationEvidence> claimEvidence(
      UUID jobId, UUID engineerId, List<UUID> evidenceIds) {
    if (evidenceIds.isEmpty()) {
      return List.of();
    }
    if (new HashSet<>(evidenceIds).size() != evidenceIds.size()) {
      throw new BusinessRuleViolation("DUPLICATE_EVIDENCE", "An evidence file is listed twice.");
    }
    List<InstallationEvidence> files = evidence.findAllByIdInAndJobId(evidenceIds, jobId);
    if (files.size() != evidenceIds.size()) {
      throw new BusinessRuleViolation(
          "EVIDENCE_NOT_FOUND", "An evidence file does not belong to this job.");
    }
    for (InstallationEvidence file : files) {
      if (!file.isUploaded()
          || !file.getUploadedBy().equals(engineerId)
          || file.getSubmissionId() != null) {
        throw new BusinessRuleViolation(
            "EVIDENCE_NOT_READY",
            "Evidence must be uploaded and confirmed, and not used by another submission.");
      }
    }
    return files;
  }

  private void saveWork(UUID submissionId, CompletionRequest request, Instant now) {
    request
        .devices()
        .forEach(d ->
            devices.save(
                InstallationDevice.of(
                    submissionId,
                    d.deviceType(),
                    d.manufacturer(),
                    d.model(),
                    d.serialNumber(),
                    d.macAddress(),
                    d.action(),
                    now)));
    request
        .materials()
        .forEach(m ->
            materials.save(
                InstallationMaterial.of(
                    submissionId, m.itemCode(), m.description(), m.quantity(), m.unit(), now)));
  }

  private static InstallationCompleted completedEvent(
      InstallationJob job, CompletionSubmission submission, Instant now) {
    return new InstallationCompleted(
        UUID.randomUUID(),
        job.getId(),
        job.getServiceId(),
        job.getBranchId(),
        submission.getId(),
        submission.getEngineerId(),
        now);
  }

  private String hashOf(CompletionRequest request) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(json.writeValueAsString(request).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Map<String, Object> summary(
      CompletionSubmission submission, InstallationJob job, String extraKey, Object extraValue) {
    Map<String, Object> summary = new LinkedHashMap<>();
    summary.put("jobNumber", job.getJobNumber());
    summary.put("syncId", submission.getSyncId().toString());
    summary.put("engineerId", submission.getEngineerId().toString());
    summary.put("status", submission.getStatus().name());
    if (submission.getConflictReason() != null) {
      summary.put("conflictReason", submission.getConflictReason().name());
    }
    summary.put(extraKey, extraValue);
    return summary;
  }

  private void record(String action, CompletionSubmission submission, Map<String, Object> summary) {
    audit.record(
        AuditEntry.builder()
            .action(action)
            .entityType("CompletionSubmission")
            .entityId(submission.getId())
            .branchId(submission.getBranchId())
            .summary(summary)
            .build());
  }
}
