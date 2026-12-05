package com.prashant.field_service_platform.subscription.facade;

import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Read-only public API of the subscription module. The lookup is limited to the caller's branches
 * (permission {@code service:read}); a service in another branch is reported as not found.
 */
public interface SubscriptionFacade {

  /**
   * @throws com.prashant.field_service_platform.shared.error.NotFoundException if not visible
   */
  ServiceView getService(UUID serviceId);

  /** Several services at once; ids the caller cannot see are left out. */
  List<ServiceView> getServices(Collection<UUID> serviceIds);

  /** The caller's services in one status, e.g. {@code PENDING}, paged in the order given. */
  PageResponse<ServiceView> findServices(String status, PageQuery page);
}
