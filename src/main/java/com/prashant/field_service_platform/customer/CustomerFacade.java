package com.prashant.field_service_platform.customer;

import java.util.UUID;

/**
 * Read-only public API of the customer module. Both lookups are limited to the caller's branches
 * (permission {@code customer:read}); a record in another branch is reported as not found.
 */
public interface CustomerFacade {

  /**
   * @throws com.prashant.field_service_platform.shared.error.NotFoundException if not visible
   */
  CustomerView getCustomer(UUID customerId);

  /**
   * @throws com.prashant.field_service_platform.shared.error.NotFoundException if not visible
   */
  AddressView getAddress(UUID addressId);
}
