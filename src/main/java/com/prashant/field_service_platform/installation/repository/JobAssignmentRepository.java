package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.JobAssignment;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobAssignmentRepository extends JpaRepository<JobAssignment, UUID> {

  /** At most one exists per job (partial unique index). */
  Optional<JobAssignment> findByJobIdAndUnassignedAtIsNull(UUID jobId);

  /** True if the engineer holds this job or ever did (a job taken away still answers to them). */
  boolean existsByJobIdAndEngineerId(UUID jobId, UUID engineerId);
}
