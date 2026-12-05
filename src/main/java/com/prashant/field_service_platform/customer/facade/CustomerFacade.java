package com.prashant.field_service_platform.customer.facade;

import java.util.Collection;
import java.util.List;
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

  /** Several customers at once; ids the caller cannot see are left out. */
  List<CustomerView> getCustomers(Collection<UUID> customerIds);

  /**
   * @throws com.prashant.field_service_platform.shared.error.NotFoundException if not visible
   */
  AddressView getAddress(UUID addressId);

  /** Several addresses at once; ids the caller cannot see are left out. */
  List<AddressView> getAddresses(Collection<UUID> addressIds);
}
