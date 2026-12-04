package com.prashant.field_service_platform.installation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.prashant.field_service_platform.installation.domain.CompletionSubmission;
import com.prashant.field_service_platform.installation.domain.ConflictReason;
import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.domain.JobStatus;
import com.prashant.field_service_platform.installation.domain.SubmissionStatus;
import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
import com.prashant.field_service_platform.shared.error.ConflictException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The job's own rules, with no Spring and no database. */
class InstallationJobTest {

  private static final Instant T0 = Instant.parse("2026-12-04T09:00:00Z");
  private static final Instant START = Instant.parse("2026-12-05T05:00:00Z");
  private static final Instant END = Instant.parse("2026-12-05T07:00:00Z");
  private static final UUID ENGINEER = UUID.randomUUID();

  private static InstallationJob newJob() {
    return InstallationJob.schedule(
        "JOB-00000001",
        UUID.randomUUID(),
        UUID.randomUUID(),
        UUID.randomUUID(),
        "{}",
        START,
        END,
        UUID.randomUUID(),
        T0);
  }

  @Test
  void aNewJobIsScheduledWithoutAnEngineer() {
    InstallationJob job = newJob();

    assertThat(job.getStatus()).isEqualTo(JobStatus.SCHEDULED);
    assertThat(job.getAssignedEngineerId()).isNull();
    assertThat(job.getCreatedAt()).isEqualTo(T0);
  }

  @Test
  void theWindowIsOptionalButMustBeCompleteAndForwards() {
    UUID id = UUID.randomUUID();
    assertThat(
            InstallationJob.schedule("J", id, id, id, "{}", null, null, id, T0).getScheduledStart())
        .isNull();

    assertThatThrownBy(() -> InstallationJob.schedule("J", id, id, id, "{}", START, null, id, T0))
        .isInstanceOf(BusinessRuleViolation.class);
    assertThatThrownBy(() -> InstallationJob.schedule("J", id, id, id, "{}", END, START, id, T0))
        .isInstanceOf(BusinessRuleViolation.class);
    assertThatThrownBy(() -> InstallationJob.schedule("J", id, id, id, "{}", START, START, id, T0))
        .isInstanceOf(BusinessRuleViolation.class);
  }

  @Test
  void assigningMovesToAssignedAndReturnsThePreviousEngineer() {
    InstallationJob job = newJob();

    assertThat(job.assign(ENGINEER, T0.plusSeconds(10))).isNull();
    UUID other = UUID.randomUUID();
    assertThat(job.assign(other, T0.plusSeconds(20))).isEqualTo(ENGINEER);

    assertThat(job.getStatus()).isEqualTo(JobStatus.ASSIGNED);
    assertThat(job.getAssignedEngineerId()).isEqualTo(other);
    assertThat(job.getUpdatedAt()).isEqualTo(T0.plusSeconds(20));
  }

  @Test
  void reschedulingChangesOnlyTheWindow() {
    InstallationJob job = newJob();
    Instant newStart = START.plusSeconds(86_400);
    Instant newEnd = END.plusSeconds(86_400);

    job.reschedule(newStart, newEnd, T0.plusSeconds(5));

    assertThat(job.getScheduledStart()).isEqualTo(newStart);
    assertThat(job.getScheduledEnd()).isEqualTo(newEnd);
    assertThat(job.getStatus()).isEqualTo(JobStatus.SCHEDULED);
  }

  @Test
  void reschedulingNeedsAValidWindow() {
    InstallationJob job = newJob();

    assertThatThrownBy(() -> job.reschedule(END, START, T0))
        .isInstanceOf(BusinessRuleViolation.class);
    assertThatThrownBy(() -> job.reschedule(null, END, T0))
        .isInstanceOf(BusinessRuleViolation.class);
  }

  @Test
  void cancellingKeepsTheReasonAndIsFinal() {
    InstallationJob job = newJob();
    job.assign(ENGINEER, T0);

    job.cancel("Customer moved house", T0.plusSeconds(30));

    assertThat(job.getStatus()).isEqualTo(JobStatus.CANCELLED);
    assertThat(job.getCancelReason()).isEqualTo("Customer moved house");
    assertThatThrownBy(() -> job.cancel("again", T0)).isInstanceOf(ConflictException.class);
    assertThatThrownBy(() -> job.assign(ENGINEER, T0)).isInstanceOf(ConflictException.class);
    assertThatThrownBy(() -> job.reschedule(START, END, T0)).isInstanceOf(ConflictException.class);
  }

  // ---------------------------------------------------------------- completion

  @Test
  void aCompletionFromTheAssigneeOnTheVersionTheySawCanBeApplied() {
    InstallationJob job = newJob();
    job.assign(ENGINEER, T0);

    assertThat(job.completionBlocker(ENGINEER, job.getVersion())).isNull();
    assertThat(job.canBeCompleted()).isTrue();

    job.complete(T0.plusSeconds(60));
    assertThat(job.getStatus()).isEqualTo(JobStatus.COMPLETED);
    assertThat(job.getCompletedAt()).isEqualTo(T0.plusSeconds(60));
    assertThat(job.canBeCompleted()).isFalse();
    assertThat(job.completionBlocker(ENGINEER, job.getVersion()))
        .isEqualTo(ConflictReason.JOB_ALREADY_COMPLETED);
  }

  @Test
  void anyChangeSinceTheEngineersVersionBlocksTheCompletionWithTheRightReason() {
    InstallationJob job = newJob();
    job.assign(ENGINEER, T0);

    assertThat(job.completionBlocker(ENGINEER, job.getVersion() + 1))
        .isEqualTo(ConflictReason.JOB_CHANGED);
    assertThat(job.completionBlocker(UUID.randomUUID(), job.getVersion()))
        .isEqualTo(ConflictReason.JOB_REASSIGNED);

    job.cancel("gone", T0.plusSeconds(5));
    assertThat(job.completionBlocker(ENGINEER, job.getVersion()))
        .isEqualTo(ConflictReason.JOB_CANCELLED);
    assertThat(job.canBeCompleted()).isFalse();
  }

  @Test
  void aSubmissionIsParkedWithItsReasonAndCanBeDecidedOnlyOnce() {
    InstallationJob job = newJob();
    job.assign(ENGINEER, T0);
    UUID reviewer = UUID.randomUUID();

    CompletionSubmission parked =
        CompletionSubmission.received(
            job, ENGINEER, UUID.randomUUID(), 0, T0, null, "hash", ConflictReason.JOB_CHANGED, T0);
    assertThat(parked.getStatus()).isEqualTo(SubmissionStatus.NEEDS_REVIEW);
    assertThat(parked.getConflictReason()).isEqualTo(ConflictReason.JOB_CHANGED);

    parked.reject(reviewer, "no photos", T0.plusSeconds(10));
    assertThat(parked.getStatus()).isEqualTo(SubmissionStatus.REJECTED);
    assertThat(parked.getResolvedBy()).isEqualTo(reviewer);
    assertThatThrownBy(() -> parked.approve(reviewer, null, T0))
        .isInstanceOf(ConflictException.class);

    CompletionSubmission applied =
        CompletionSubmission.received(
            job, ENGINEER, UUID.randomUUID(), 0, T0, null, "hash", null, T0);
    assertThat(applied.getStatus()).isEqualTo(SubmissionStatus.APPLIED);
    assertThatThrownBy(() -> applied.reject(reviewer, null, T0))
        .isInstanceOf(ConflictException.class);
  }
}
