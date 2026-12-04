package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.CompletionSubmission;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface CompletionSubmissionRepository
    extends JpaRepository<CompletionSubmission, UUID>,
        JpaSpecificationExecutor<CompletionSubmission> {

  Optional<CompletionSubmission> findByJobIdAndSyncId(UUID jobId, UUID syncId);
}
