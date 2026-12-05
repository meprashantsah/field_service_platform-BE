package com.prashant.field_service_platform.installation.facade;

import java.util.Optional;
import java.util.UUID;

/** Public API of the installation module, limited to branches where the caller may read jobs. */
public interface InstallationFacade {

  /** The service's current job: the open or completed one, never a cancelled one. */
  Optional<JobStatusView> findJobForService(UUID serviceId);
}
