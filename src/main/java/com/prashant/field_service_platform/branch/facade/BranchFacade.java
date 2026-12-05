package com.prashant.field_service_platform.branch.facade;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Public API of the branch module. */
public interface BranchFacade {

  /** Branches with these ids; unknown ids are skipped. */
  List<BranchView> findAllById(Collection<UUID> ids);
}
