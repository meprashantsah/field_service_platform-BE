package com.prashant.field_service_platform.installation.domain;

import com.prashant.field_service_platform.installation.enums.ConflictReason;
import com.prashant.field_service_platform.installation.enums.JobStatus;
import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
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
 * One installation visit for one service. The address is copied in when the job is created, so
 * later edits to the customer's address never change a visit already planned.
 */
@Entity
@Table(name = "installation_job")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InstallationJob {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  @Column(name = "job_number")
  private String jobNumber;

  @Column(name = "service_id")
  private UUID serviceId;

  @Column(name = "customer_id")
  private UUID customerId;

  @Column(name = "branch_id")
  private UUID branchId;

  /** JSON text; the column is jsonb, so it is cast on the way in and out. */
  @Column(name = "address_snapshot", columnDefinition = "jsonb")
  @ColumnTransformer(read = "address_snapshot::text", write = "CAST(? AS jsonb)")
  private String addressSnapshot;

  @Enumerated(EnumType.STRING)
  private JobStatus status;

  @Column(name = "assigned_engineer_id")
  private @Nullable UUID assignedEngineerId;

  @Column(name = "scheduled_start")
  private @Nullable Instant scheduledStart;

  @Column(name = "scheduled_end")
  private @Nullable Instant scheduledEnd;

  @Column(name = "cancel_reason")
  private @Nullable String cancelReason;

  @Column(name = "completed_at")
  private @Nullable Instant completedAt;

  @Column(name = "created_by")
  private UUID createdBy;

  @Column(name = "created_at")
  private Instant createdAt;

  @Column(name = "updated_at")
  private Instant updatedAt;

  /** Bumped by every change; the field app sends the one it last saw. */
  @Version private long version;

  @Builder(access = AccessLevel.PRIVATE)
  private InstallationJob(
      String jobNumber,
      UUID serviceId,
      UUID customerId,
      UUID branchId,
      String addressSnapshot,
      @Nullable Instant scheduledStart,
      @Nullable Instant scheduledEnd,
      UUID createdBy,
      Instant now) {
    this.jobNumber = jobNumber;
    this.serviceId = serviceId;
    this.customerId = customerId;
    this.branchId = branchId;
    this.addressSnapshot = addressSnapshot;
    this.status = JobStatus.SCHEDULED;
    this.scheduledStart = scheduledStart;
    this.scheduledEnd = scheduledEnd;
    this.createdBy = createdBy;
    this.createdAt = now;
    this.updatedAt = now;
  }

  /** The window is optional, but if given it must be complete and run forwards. */
  public static InstallationJob schedule(
      String jobNumber,
      UUID serviceId,
      UUID customerId,
      UUID branchId,
      String addressSnapshot,
      @Nullable Instant start,
      @Nullable Instant end,
      UUID createdBy,
      Instant now) {
    if (start != null || end != null) {
      requireValidWindow(start, end);
    }
    return InstallationJob.builder()
        .jobNumber(jobNumber)
        .serviceId(serviceId)
        .customerId(customerId)
        .branchId(branchId)
        .addressSnapshot(addressSnapshot)
        .scheduledStart(start)
        .scheduledEnd(end)
        .createdBy(createdBy)
        .now(now)
        .build();
  }

  /** Returns the engineer who had the job before, or null. */
  public @Nullable UUID assign(UUID engineerId, Instant now) {
    status.requireMoveTo(JobStatus.ASSIGNED);
    UUID previous = assignedEngineerId;
    assignedEngineerId = engineerId;
    status = JobStatus.ASSIGNED;
    updatedAt = now;
    return previous;
  }

  /** The assigned engineer begins the visit. */
  public void start(Instant now) {
    status.requireMoveTo(JobStatus.IN_PROGRESS);
    status = JobStatus.IN_PROGRESS;
    updatedAt = now;
  }

  public void reschedule(@Nullable Instant start, @Nullable Instant end, Instant now) {
    if (!status.isEditable()) {
      throw new ConflictException(
          "ILLEGAL_JOB_TRANSITION", "A job that is " + status + " cannot be rescheduled.");
    }
    requireValidWindow(start, end);
    scheduledStart = start;
    scheduledEnd = end;
    updatedAt = now;
  }

  public void cancel(String reason, Instant now) {
    status.requireMoveTo(JobStatus.CANCELLED);
    status = JobStatus.CANCELLED;
    cancelReason = reason;
    updatedAt = now;
  }

  /**
   * Why a completion from this engineer, based on the version they saw, cannot be applied now; null
   * when it can. This is the strict rule: any change since their version needs the office to look.
   */
  public @Nullable ConflictReason completionBlocker(UUID engineerId, long baseVersion) {
    if (status == JobStatus.COMPLETED) {
      return ConflictReason.JOB_ALREADY_COMPLETED;
    }
    if (status == JobStatus.CANCELLED) {
      return ConflictReason.JOB_CANCELLED;
    }
    if (!engineerId.equals(assignedEngineerId)) {
      return ConflictReason.JOB_REASSIGNED;
    }
    if (version != baseVersion) {
      return ConflictReason.JOB_CHANGED;
    }
    return null;
  }

  /** The office may approve a parked completion only while the job can still be completed. */
  public boolean canBeCompleted() {
    return status.canMoveTo(JobStatus.COMPLETED);
  }

  public void complete(Instant now) {
    status.requireMoveTo(JobStatus.COMPLETED);
    status = JobStatus.COMPLETED;
    completedAt = now;
    updatedAt = now;
  }

  private static void requireValidWindow(@Nullable Instant start, @Nullable Instant end) {
    if (start == null || end == null || !end.isAfter(start)) {
      throw new BusinessRuleViolation(
          "INVALID_SCHEDULE_WINDOW", "The visit window needs a start and an end after it.");
    }
  }
}
