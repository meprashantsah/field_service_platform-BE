package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.InstallationDevice;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InstallationDeviceRepository extends JpaRepository<InstallationDevice, UUID> {

  List<InstallationDevice> findBySubmissionIdIn(Collection<UUID> submissionIds);
}
