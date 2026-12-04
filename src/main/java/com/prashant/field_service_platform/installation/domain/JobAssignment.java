package com.prashant.field_service_platform.installation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

/** Who held a job and when. It lets an engineer's pull learn that a job was taken away. */
@Entity
@Table(name = "installation_job_assignment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JobAssignment {

  public static final String REASSIGNED = "REASSIGNED";
  public static final String JOB_CANCELLED = "JOB_CANCELLED";

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  @Column(name = "job_id")
  private UUID jobId;

  @Column(name = "branch_id")
  private UUID branchId;

  @Column(name = "engineer_id")
  private UUID engineerId;

  @Column(name = "assigned_by")
  private UUID assignedBy;

  @Column(name = "assigned_at")
  private Instant assignedAt;

  @Column(name = "unassigned_at")
  private @Nullable Instant unassignedAt;

  @Column(name = "unassign_reason")
  private @Nullable String unassignReason;

  public static JobAssignment start(
      UUID jobId, UUID branchId, UUID engineerId, UUID assignedBy, Instant now) {
    JobAssignment assignment = new JobAssignment();
    assignment.jobId = jobId;
    assignment.branchId = branchId;
    assignment.engineerId = engineerId;
    assignment.assignedBy = assignedBy;
    assignment.assignedAt = now;
    return assignment;
  }

  public void end(String reason, Instant now) {
    unassignedAt = now;
    unassignReason = reason;
  }
}
