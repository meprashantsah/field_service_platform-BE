package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.domain.JobStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Office queries go through a BranchScopeSpecification; the engineer queries scope by branch too.
 */
public interface InstallationJobRepository
    extends JpaRepository<InstallationJob, UUID>, JpaSpecificationExecutor<InstallationJob> {

  /** The job's branch, read without loading the job (so a later lock reads fresh state). */
  @Query("select j.branchId from InstallationJob j where j.id = :jobId")
  Optional<UUID> findBranchId(@Param("jobId") UUID jobId);

  /** Takes the row lock: completions and decisions on one job line up behind each other. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select j from InstallationJob j where j.id = :jobId")
  Optional<InstallationJob> lockById(@Param("jobId") UUID jobId);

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
   * Incremental pull: my jobs changed since a moment (including cancelled ones) plus the jobs that
   * were taken away from me since then ({@code takenAwayJobIds}, looked up by the caller so each
   * half of the OR is an index lookup instead of a scan of every job).
   */
  @Query(
      """
      select j from InstallationJob j
      where (j.assignedEngineerId = :engineerId
             and j.branchId in :branchIds
             and j.updatedAt > :since)
         or (j.id in :takenAwayJobIds
             and (j.assignedEngineerId is null or j.assignedEngineerId <> :engineerId))
      """)
  Page<InstallationJob> findChangedFor(
      @Param("engineerId") UUID engineerId,
      @Param("branchIds") Collection<UUID> branchIds,
      @Param("since") Instant since,
      @Param("takenAwayJobIds") Collection<UUID> takenAwayJobIds,
      Pageable pageable);
}
