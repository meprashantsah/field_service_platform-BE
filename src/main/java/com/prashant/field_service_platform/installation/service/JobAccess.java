package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.installation.repository.InstallationJobRepository;
import com.prashant.field_service_platform.installation.repository.JobAssignmentRepository;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Who may work on or read a job's completion data. Everyone else gets a 404. */
@Component
@RequiredArgsConstructor
class JobAccess {

  private final InstallationJobRepository jobs;
  private final JobAssignmentRepository assignments;

  /**
   * An engineer who holds the job or ever did (a job taken away while they were offline still
   * answers to them, so their work is kept). Returns the job's branch.
   */
  UUID requireEngineerOn(UUID jobId, CurrentUser user) {
    UUID branchId = jobs.findBranchId(jobId).orElseThrow(JobSpecs::notFound);
    boolean inScope = user.branchesWith(JobSpecs.COMPLETE).contains(branchId);
    if (!inScope || !assignments.existsByJobIdAndEngineerId(jobId, user.userId())) {
      throw JobSpecs.notFound();
    }
    return branchId;
  }

  /** Office staff who can read jobs in the job's branch. */
  void requireOfficeRead(UUID jobId, CurrentUser user) {
    UUID branchId = jobs.findBranchId(jobId).orElseThrow(JobSpecs::notFound);
    if (!user.branchesWith(JobSpecs.READ).contains(branchId)) {
      throw JobSpecs.notFound();
    }
  }
}
