package com.prashant.field_service_platform.catalog.facade;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Read-only public API of the catalog module. Plans are shared by all branches. */
public interface CatalogFacade {

  /** The newest published version of every active plan. */
  List<PlanVersionView> currentPlans();

  /**
   * One version in any status; the caller decides whether it may be sold.
   *
   * @throws com.prashant.field_service_platform.shared.error.NotFoundException if there is none
   */
  PlanVersionView getVersion(UUID planId, int versionNumber);

  /** Several versions at once, e.g. to name the plans of a list of services. */
  List<PlanVersionView> getVersions(Collection<UUID> planVersionIds);
}
