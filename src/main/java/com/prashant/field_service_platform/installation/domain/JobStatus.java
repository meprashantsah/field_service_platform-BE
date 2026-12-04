package com.prashant.field_service_platform.installation.domain;

import com.prashant.field_service_platform.shared.error.ConflictException;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Job lifecycle with the legal moves in one table. ASSIGNED to ASSIGNED is a reassignment. The same
 * table is enforced by a trigger in the database (V10).
 */
public enum JobStatus {
  SCHEDULED,
  ASSIGNED,
  IN_PROGRESS,
  COMPLETED,
  CANCELLED;

  private static final Map<JobStatus, Set<JobStatus>> ALLOWED =
      Map.of(
          SCHEDULED, EnumSet.of(ASSIGNED, CANCELLED),
          ASSIGNED, EnumSet.of(ASSIGNED, IN_PROGRESS, COMPLETED, CANCELLED),
          IN_PROGRESS, EnumSet.of(COMPLETED, CANCELLED),
          COMPLETED, EnumSet.noneOf(JobStatus.class),
          CANCELLED, EnumSet.noneOf(JobStatus.class));

  public boolean canMoveTo(JobStatus next) {
    return ALLOWED.get(this).contains(next);
  }

  /** Throws a 409 when the move is not in the table. */
  public void requireMoveTo(JobStatus next) {
    if (!canMoveTo(next)) {
      throw new ConflictException(
          "ILLEGAL_JOB_TRANSITION", "A job that is " + this + " cannot become " + next + ".");
    }
  }

  /** Visit time and assignee may only change before the engineer starts. */
  public boolean isEditable() {
    return this == SCHEDULED || this == ASSIGNED;
  }
}
