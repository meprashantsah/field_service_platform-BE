package com.prashant.field_service_platform.customer.service;

import com.prashant.field_service_platform.customer.domain.Customer;
import com.prashant.field_service_platform.customer.domain.ServiceAddress;
import com.prashant.field_service_platform.customer.dto.AddressRequest;
import com.prashant.field_service_platform.customer.dto.CustomerResponse;
import com.prashant.field_service_platform.customer.dto.CustomerResponse.AddressResponse;
import com.prashant.field_service_platform.customer.dto.RegisterCustomerRequest;
import com.prashant.field_service_platform.customer.facade.AddressView;
import com.prashant.field_service_platform.customer.facade.CustomerFacade;
import com.prashant.field_service_platform.customer.facade.CustomerView;
import com.prashant.field_service_platform.customer.repository.CustomerRepository;
import com.prashant.field_service_platform.customer.repository.ServiceAddressRepository;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.BranchScopeSpecification;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customers and their addresses: registering them, the office reads, and the facade other modules
 * use. Everything is limited to the caller's branches: a customer elsewhere is "not found" (404),
 * and the branch of a new customer must be one where the caller may register customers.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CustomerService implements CustomerFacade {

  private static final String READ = "customer:read";
  private static final String CREATE = "customer:create";
  private static final String UPDATE = "customer:update";

  private final CustomerRepository customers;
  private final ServiceAddressRepository addresses;
  private final AuditPort audit;

  // ---------------------------------------------------------------- office use cases

  @Transactional
  public CustomerResponse register(RegisterCustomerRequest request) {
    if (!CurrentUser.current().branchesWith(CREATE).contains(request.branchId())) {
      throw new NotFoundException("BRANCH_NOT_FOUND", "Branch not found.");
    }
    String phone = request.phone().trim();
    if (customers.phoneTaken(request.branchId(), phone)) {
      throw phoneTaken();
    }
    UUID id;
    try {
      id =
          customers.insertCustomer(
              request.branchId(),
              typeOf(request),
              request.fullName().trim(),
              blankToNull(request.email()),
              phone,
              CurrentUser.current().userId());
    } catch (DataIntegrityViolationException e) { // a concurrent registration with the same phone
      throw phoneTaken();
    }
    insertAddress(id, request.branchId(), request.address());
    CustomerResponse registered = get(id);
    record(
        "customer.registered",
        id,
        request.branchId(),
        Map.of("type", typeOf(request), "customerNumber", registered.customerNumber()));
    return registered;
  }

  public PageResponse<CustomerResponse> list(
      @Nullable String q, @Nullable Integer page, @Nullable Integer size) {
    PageQuery paging = PageQuery.parse(page, size, Sort.by("createdAt").descending());
    Specification<Customer> spec =
        BranchScopeSpecification.inBranches(CurrentUser.current().branchesWith(READ));
    if (q != null && !q.isBlank()) {
      String prefix = q.trim().toLowerCase(Locale.ROOT) + "%";
      spec =
          spec.and((root, query, builder) ->
              builder.or(
                  builder.like(builder.lower(root.get("fullName")), prefix),
                  builder.like(root.get("phone"), prefix),
                  builder.like(builder.lower(root.get("customerNumber")), prefix)));
    }
    var found = customers.findAll(spec, paging.toPageable());
    Map<UUID, List<ServiceAddress>> byCustomer =
        addressesOf(found.getContent().stream().map(Customer::getId).toList());
    return PageResponse.from(
        found, c -> toResponse(c, byCustomer.getOrDefault(c.getId(), List.of())));
  }

  public CustomerResponse get(UUID customerId) {
    Customer customer = visibleCustomer(customerId, READ);
    return toResponse(
        customer, addressesOf(List.of(customerId)).getOrDefault(customerId, List.of()));
  }

  @Transactional
  public AddressResponse addAddress(UUID customerId, AddressRequest request) {
    Customer customer = visibleCustomer(customerId, UPDATE);
    UUID id = insertAddress(customerId, customer.getBranchId(), request);
    record(
        "customer.address-added",
        customerId,
        customer.getBranchId(),
        Map.of(
            "addressId", id,
            "customerNumber", customer.getCustomerNumber(),
            "label", request.label().trim()));
    return addresses
        .findById(id)
        .map(CustomerService::toResponse)
        .orElseThrow(() -> new NotFoundException("ADDRESS_NOT_FOUND", "Address not found."));
  }

  // ---------------------------------------------------------------- facade for other modules

  @Override
  public CustomerView getCustomer(UUID customerId) {
    return view(visibleCustomer(customerId, READ));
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

  @Override
  public AddressView getAddress(UUID addressId) {
    ServiceAddress a =
        addresses
            .findOne(visible(addressId))
            .orElseThrow(() -> new NotFoundException("ADDRESS_NOT_FOUND", "Address not found."));
    return addressView(a);
  }

  @Override
  public List<AddressView> getAddresses(Collection<UUID> addressIds) {
    if (addressIds.isEmpty()) {
      return List.of();
    }
    Specification<ServiceAddress> byIds = (root, query, builder) -> root.get("id").in(addressIds);
    Set<UUID> scope = CurrentUser.current().branchesWith(READ);
    return addresses.findAll(byIds.and(BranchScopeSpecification.inBranches(scope))).stream()
        .map(CustomerService::addressView)
        .toList();
  }

  // ---------------------------------------------------------------- helpers

  /**
   * The customer must be visible (read) and in a branch where the caller holds {@code permission}.
   */
  private Customer visibleCustomer(UUID customerId, String permission) {
    return customers
        .findOne(visible(customerId))
        .filter(c -> CurrentUser.current().branchesWith(permission).contains(c.getBranchId()))
        .orElseThrow(() -> new NotFoundException("CUSTOMER_NOT_FOUND", "Customer not found."));
  }

  /** The id match AND the caller's branch scope; a record outside the scope is "not found". */
  private static <T> Specification<T> visible(UUID id) {
    Set<UUID> scope = CurrentUser.current().branchesWith(READ);
    Specification<T> byId = (root, query, builder) -> builder.equal(root.get("id"), id);
    return byId.and(BranchScopeSpecification.inBranches(scope));
  }

  private Map<UUID, List<ServiceAddress>> addressesOf(Collection<UUID> customerIds) {
    if (customerIds.isEmpty()) {
      return Map.of();
    }
    Specification<ServiceAddress> forCustomers =
        (root, query, builder) -> root.get("customerId").in(customerIds);
    return addresses
        .findAll(
            forCustomers.and(
                BranchScopeSpecification.inBranches(CurrentUser.current().branchesWith(READ))),
            Sort.by("label"))
        .stream()
        .collect(Collectors.groupingBy(ServiceAddress::getCustomerId));
  }

  private UUID insertAddress(UUID customerId, UUID branchId, AddressRequest a) {
    return addresses.insertAddress(
        customerId,
        branchId,
        a.label().trim(),
        a.line1().trim(),
        a.line2(),
        a.city().trim(),
        a.state(),
        a.postalCode().trim(),
        a.country() == null ? "IN" : a.country(),
        a.latitude(),
        a.longitude(),
        a.accessNotes());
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

  private static AddressView addressView(ServiceAddress a) {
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

  private static CustomerResponse toResponse(Customer c, List<ServiceAddress> found) {
    return new CustomerResponse(
        c.getId(),
        c.getCustomerNumber(),
        c.getBranchId(),
        c.getType(),
        c.getFullName(),
        c.getEmail(),
        c.getPhone(),
        c.getStatus(),
        c.getCreatedAt(),
        found.stream().map(CustomerService::toResponse).toList());
  }

  private static AddressResponse toResponse(ServiceAddress a) {
    return new AddressResponse(
        a.getId(),
        a.getCustomerId(),
        a.getLabel(),
        a.getLine1(),
        a.getLine2(),
        a.getCity(),
        a.getState(),
        a.getPostalCode(),
        a.getCountry(),
        a.getLatitude(),
        a.getLongitude(),
        a.getAccessNotes());
  }

  private void record(String action, UUID customerId, UUID branchId, Map<String, Object> summary) {
    audit.record(
        AuditEntry.builder()
            .action(action)
            .entityType("Customer")
            .entityId(customerId)
            .branchId(branchId)
            .summary(summary)
            .build());
  }

  private static String typeOf(RegisterCustomerRequest request) {
    return request.type() == null ? "INDIVIDUAL" : request.type();
  }

  private static ConflictException phoneTaken() {
    return new ConflictException(
        "CUSTOMER_PHONE_EXISTS", "A customer with this phone number is already registered here.");
  }

  private static @Nullable String blankToNull(@Nullable String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
