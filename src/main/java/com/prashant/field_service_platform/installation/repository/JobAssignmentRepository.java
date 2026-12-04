package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.JobAssignment;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JobAssignmentRepository extends JpaRepository<JobAssignment, UUID> {

  /** At most one exists per job (partial unique index). */
  Optional<JobAssignment> findByJobIdAndUnassignedAtIsNull(UUID jobId);

  /** True if the engineer holds this job or ever did (a job taken away still answers to them). */
  boolean existsByJobIdAndEngineerId(UUID jobId, UUID engineerId);

  /** Jobs this engineer was taken off since a moment (index on engineer and unassigned time). */
  @Query(
      "select a.jobId from JobAssignment a"
          + " where a.engineerId = :engineerId and a.unassignedAt > :since")
  Set<UUID> findJobIdsUnassignedSince(
      @Param("engineerId") UUID engineerId, @Param("since") Instant since);
}
