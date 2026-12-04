package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.InstallationEvidence;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InstallationEvidenceRepository extends JpaRepository<InstallationEvidence, UUID> {

  Optional<InstallationEvidence> findByJobIdAndClientFileId(UUID jobId, UUID clientFileId);

  Optional<InstallationEvidence> findByIdAndJobId(UUID id, UUID jobId);

  List<InstallationEvidence> findAllByIdInAndJobId(Collection<UUID> ids, UUID jobId);

  List<InstallationEvidence> findBySubmissionIdIn(Collection<UUID> submissionIds);

  long countByJobId(UUID jobId);
}
