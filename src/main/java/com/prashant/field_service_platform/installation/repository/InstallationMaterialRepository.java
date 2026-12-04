package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.InstallationMaterial;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InstallationMaterialRepository extends JpaRepository<InstallationMaterial, UUID> {

  List<InstallationMaterial> findBySubmissionIdIn(Collection<UUID> submissionIds);
}
