package com.prashant.field_service_platform.customer.service;

import com.prashant.field_service_platform.customer.AddressView;
import com.prashant.field_service_platform.customer.CustomerFacade;
import com.prashant.field_service_platform.customer.CustomerView;
import com.prashant.field_service_platform.customer.domain.Customer;
import com.prashant.field_service_platform.customer.domain.ServiceAddress;
import com.prashant.field_service_platform.customer.repository.CustomerRepository;
import com.prashant.field_service_platform.customer.repository.ServiceAddressRepository;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.security.BranchScopeSpecification;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class CustomerService implements CustomerFacade {

  private static final String READ = "customer:read";

  private final CustomerRepository customers;
  private final ServiceAddressRepository addresses;

  @Override
  public CustomerView getCustomer(UUID customerId) {
    Customer c =
        customers
            .findOne(visible(customerId))
            .orElseThrow(() -> new NotFoundException("CUSTOMER_NOT_FOUND", "Customer not found."));
    return view(c);
  }

  @Override
  public List<CustomerView> getCustomers(Collection<UUID> customerIds) {
    if (customerIds.isEmpty()) {
      return List.of();
    }
    Specification<Customer> byIds = (root, query, builder) -> root.get("id").in(customerIds);
    Set<UUID> scope = CurrentUser.current().branchesWith(READ);
    return customers.findAll(byIds.and(BranchScopeSpecification.inBranches(scope))).stream()
        .map(CustomerService::view)
        .toList();
  }

  private static CustomerView view(Customer c) {
    return new CustomerView(
        c.getId(),
        c.getCustomerNumber(),
        c.getBranchId(),
        c.getFullName(),
        c.getEmail(),
        c.getPhone(),
        c.getStatus());
  }

  @Override
  public AddressView getAddress(UUID addressId) {
    ServiceAddress a =
        addresses
            .findOne(visible(addressId))
            .orElseThrow(() -> new NotFoundException("ADDRESS_NOT_FOUND", "Address not found."));
    return AddressView.builder()
        .id(a.getId())
        .customerId(a.getCustomerId())
        .branchId(a.getBranchId())
        .label(a.getLabel())
        .line1(a.getLine1())
        .line2(a.getLine2())
        .city(a.getCity())
        .state(a.getState())
        .postalCode(a.getPostalCode())
        .country(a.getCountry())
        .latitude(a.getLatitude())
        .longitude(a.getLongitude())
        .accessNotes(a.getAccessNotes())
        .build();
  }

  /** The id match AND the caller's branch scope; a record outside the scope is "not found". */
  private static <T> Specification<T> visible(UUID id) {
    Set<UUID> scope = CurrentUser.current().branchesWith(READ);
    Specification<T> byId = (root, query, builder) -> builder.equal(root.get("id"), id);
    return byId.and(BranchScopeSpecification.inBranches(scope));
  }
}
