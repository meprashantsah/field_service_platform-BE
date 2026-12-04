package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.domain.JobStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Office queries go through a BranchScopeSpecification; the engineer queries scope by branch too.
 */
public interface InstallationJobRepository
    extends JpaRepository<InstallationJob, UUID>, JpaSpecificationExecutor<InstallationJob> {

  @Query(
      value = "SELECT 'JOB-' || lpad(nextval('installation_job_number_seq')::text, 8, '0')",
      nativeQuery = true)
  String nextJobNumber();

  /** Which of these services already have a job that is not cancelled (the one-open-job rule). */
  @Query(
      """
      select j.serviceId from InstallationJob j
      where j.serviceId in :serviceIds and j.status <> com.prashant.field_service_platform.installation.domain.JobStatus.CANCELLED
      """)
  Set<UUID> findServiceIdsWithJob(@Param("serviceIds") Collection<UUID> serviceIds);

  /** First pull: the jobs an engineer currently has to do. */
  @Query(
      """
      select j from InstallationJob j
      where j.assignedEngineerId = :engineerId
        and j.branchId in :branchIds
        and j.status in :statuses
      """)
  Page<InstallationJob> findActiveFor(
      @Param("engineerId") UUID engineerId,
      @Param("branchIds") Collection<UUID> branchIds,
      @Param("statuses") Collection<JobStatus> statuses,
      Pageable pageable);

  /**
   * Incremental pull: my jobs changed since a moment (including cancelled ones) plus jobs that were
   * taken away from me since then.
   */
  @Query(
      """
      select j from InstallationJob j
      where (j.assignedEngineerId = :engineerId
             and j.branchId in :branchIds
             and j.updatedAt > :since)
         or ((j.assignedEngineerId is null or j.assignedEngineerId <> :engineerId)
             and j.id in (select a.jobId from JobAssignment a
                          where a.engineerId = :engineerId and a.unassignedAt > :since))
      """)
  Page<InstallationJob> findChangedFor(
      @Param("engineerId") UUID engineerId,
      @Param("branchIds") Collection<UUID> branchIds,
      @Param("since") Instant since,
      Pageable pageable);
}
