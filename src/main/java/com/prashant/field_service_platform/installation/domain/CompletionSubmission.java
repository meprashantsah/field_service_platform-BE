package com.prashant.field_service_platform.installation.domain;

import com.prashant.field_service_platform.installation.enums.ConflictReason;
import com.prashant.field_service_platform.installation.enums.SubmissionStatus;
import com.prashant.field_service_platform.shared.error.ConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

/**
 * One attempt by an engineer to complete a job, online or after being offline. It is stored even
 * when it cannot be applied, so nothing the engineer did on site is lost; the office decides.
 */
@Entity
@Table(name = "installation_completion_submission")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CompletionSubmission {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  @Column(name = "job_id")
  private UUID jobId;

  @Column(name = "branch_id")
  private UUID branchId;

  @Column(name = "engineer_id")
  private UUID engineerId;

  /** Made once on the device; every retry of this submission carries the same one. */
  @Column(name = "sync_id")
  private UUID syncId;

  /** The job version the engineer last saw. */
  @Column(name = "base_version")
  private long baseVersion;

  @Enumerated(EnumType.STRING)
  private SubmissionStatus status;

  @Enumerated(EnumType.STRING)
  @Column(name = "conflict_reason")
  private @Nullable ConflictReason conflictReason;

  /** The device clock: data only, never used for ordering. */
  @Column(name = "completed_at_client")
  private Instant completedAtClient;

  @Column(name = "received_at")
  private Instant receivedAt;

  private @Nullable String notes;

  /** The response given the first time, JSON text; a repeat of the same sync id gets it again. */
  @Column(name = "result_snapshot", columnDefinition = "jsonb")
  @ColumnTransformer(read = "result_snapshot::text", write = "CAST(? AS jsonb)")
  private @Nullable String resultSnapshot;

  /** Fingerprint of the request body, to tell a retry from a different body with the same id. */
  @Column(name = "request_hash")
  private String requestHash;

  @Column(name = "resolved_by")
  private @Nullable UUID resolvedBy;

  @Column(name = "resolved_at")
  private @Nullable Instant resolvedAt;

  @Column(name = "resolution_note")
  private @Nullable String resolutionNote;

  @Column(name = "created_at")
  private Instant createdAt;

  @Version private long version;

  @Builder(access = AccessLevel.PRIVATE)
  private CompletionSubmission(
      UUID jobId,
      UUID branchId,
      UUID engineerId,
      UUID syncId,
      long baseVersion,
      SubmissionStatus status,
      @Nullable ConflictReason conflictReason,
      Instant completedAtClient,
      @Nullable String notes,
      String requestHash,
      Instant now) {
    this.jobId = jobId;
    this.branchId = branchId;
    this.engineerId = engineerId;
    this.syncId = syncId;
    this.baseVersion = baseVersion;
    this.status = status;
    this.conflictReason = conflictReason;
    this.completedAtClient = completedAtClient;
    this.receivedAt = now;
    this.notes = notes;
    this.requestHash = requestHash;
    this.createdAt = now;
  }

  /** Stored as APPLIED when nothing blocks it, otherwise parked as NEEDS_REVIEW with the reason. */
  public static CompletionSubmission received(
      InstallationJob job,
      UUID engineerId,
      UUID syncId,
      long baseVersion,
      Instant completedAtClient,
      @Nullable String notes,
      String requestHash,
      @Nullable ConflictReason blocker,
      Instant now) {
    return CompletionSubmission.builder()
        .jobId(job.getId())
        .branchId(job.getBranchId())
        .engineerId(engineerId)
        .syncId(syncId)
        .baseVersion(baseVersion)
        .status(blocker == null ? SubmissionStatus.APPLIED : SubmissionStatus.NEEDS_REVIEW)
        .conflictReason(blocker)
        .completedAtClient(completedAtClient)
        .notes(notes)
        .requestHash(requestHash)
        .now(now)
        .build();
  }

  public void recordResult(String json) {
    this.resultSnapshot = json;
  }

  public void approve(UUID reviewer, @Nullable String note, Instant now) {
    resolve(SubmissionStatus.APPROVED, reviewer, note, now);
  }

  public void reject(UUID reviewer, @Nullable String note, Instant now) {
    resolve(SubmissionStatus.REJECTED, reviewer, note, now);
  }

  private void resolve(
      SubmissionStatus outcome, UUID reviewer, @Nullable String note, Instant now) {
    if (status != SubmissionStatus.NEEDS_REVIEW) {
      throw new ConflictException(
          "SUBMISSION_NOT_REVIEWABLE", "Only a submission waiting for review can be resolved.");
    }
    this.status = outcome;
    this.resolvedBy = reviewer;
    this.resolvedAt = now;
    this.resolutionNote = note;
  }
}
