package com.prashant.field_service_platform.subscription.service;

import com.prashant.field_service_platform.catalog.facade.CatalogFacade;
import com.prashant.field_service_platform.catalog.facade.PlanVersionView;
import com.prashant.field_service_platform.customer.facade.AddressView;
import com.prashant.field_service_platform.customer.facade.CustomerFacade;
import com.prashant.field_service_platform.customer.facade.CustomerView;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.BranchScopeSpecification;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.subscription.domain.CustomerService;
import com.prashant.field_service_platform.subscription.dto.CreateServiceRequest;
import com.prashant.field_service_platform.subscription.dto.ServiceResponse;
import com.prashant.field_service_platform.subscription.facade.ServiceView;
import com.prashant.field_service_platform.subscription.facade.SubscriptionFacade;
import com.prashant.field_service_platform.subscription.repository.CustomerServiceRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Services (what a customer bought): selling a plan at one of the customer's addresses, the office
 * reads, and the facade other modules use. The plan version's terms are copied into the new
 * service, so later plan changes never alter it. A new service starts PENDING.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SubscriptionService implements SubscriptionFacade {

  private static final String CREATE = "service:create";
  private static final String READ = "service:read";
  private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};

  private final CustomerFacade customers;
  private final CatalogFacade catalog;
  private final CustomerServiceRepository services;
  private final AuditPort audit;
  private final JsonMapper json;

  // ---------------------------------------------------------------- office use cases

  @Transactional
  public ServiceResponse create(UUID customerId, CreateServiceRequest request) {
    CustomerView customer = customers.getCustomer(customerId);
    if (!CurrentUser.current().branchesWith(CREATE).contains(customer.branchId())) {
      throw new NotFoundException("CUSTOMER_NOT_FOUND", "Customer not found.");
    }
    AddressView address = customers.getAddress(request.addressId());
    if (!address.customerId().equals(customerId)) {
      throw new NotFoundException("ADDRESS_NOT_FOUND", "Address not found.");
    }
    PlanVersionView plan = catalog.getVersion(request.planId(), request.planVersionNumber());
    if (!"PUBLISHED".equals(plan.status())) {
      throw new ConflictException(
          "PLAN_VERSION_NOT_AVAILABLE", "That plan version cannot be sold.");
    }

    if (services.liveServiceExists(customerId, address.id(), plan.planId())) {
      throw alreadyHasPlan();
    }
    UUID id;
    try {
      id =
          services.insertService(
              customerId,
              customer.branchId(),
              address.id(),
              plan.planId(),
              plan.planVersionId(),
              plan.price(),
              plan.currency(),
              plan.billingPeriod(),
              plan.contractMonths(),
              plan.installationRequired(),
              plan.paymentRequired(),
              plan.benefitsJson(),
              CurrentUser.current().userId());
    } catch (DataIntegrityViolationException e) { // a concurrent sale of the same plan here
      throw alreadyHasPlan();
    }
    audit.record(
        AuditEntry.builder()
            .action("subscription.service.created")
            .entityType("Service")
            .entityId(id)
            .branchId(customer.branchId())
            .summary(
                Map.of(
                    "customerId", customerId.toString(),
                    "customerNumber", customer.customerNumber(),
                    "addressId", address.id().toString(),
                    "plan", plan.planCode() + " v" + plan.versionNumber()))
            .build());
    return toResponse(visible(id), plan);
  }

  public PageResponse<ServiceResponse> listForCustomer(
      UUID customerId, @Nullable Integer page, @Nullable Integer size) {
    PageQuery paging = PageQuery.parse(page, size, Sort.by("createdAt").descending());
    customers.getCustomer(customerId); // 404 unless the customer is visible
    Specification<CustomerService> ofCustomer =
        (root, query, builder) -> builder.equal(root.get("customerId"), customerId);
    Page<CustomerService> found = services.findAll(ofCustomer.and(inScope()), paging.toPageable());
    Map<UUID, PlanVersionView> plans =
        catalog.getVersions(found.stream().map(CustomerService::getPlanVersionId).toList()).stream()
            .collect(Collectors.toMap(PlanVersionView::planVersionId, Function.identity()));
    return PageResponse.from(found, s -> toResponse(s, plans.get(s.getPlanVersionId())));
  }

  // ---------------------------------------------------------------- facade for other modules

  @Override
  public ServiceView getService(UUID serviceId) {
    return views(List.of(visible(serviceId))).getFirst();
  }

  @Override
  public List<ServiceView> getServices(Collection<UUID> serviceIds) {
    if (serviceIds.isEmpty()) {
      return List.of();
    }
    Specification<CustomerService> byIds = (root, query, builder) -> root.get("id").in(serviceIds);
    return views(services.findAll(byIds.and(inScope())));
  }

  @Override
  public PageResponse<ServiceView> findServices(String status, PageQuery page) {
    Specification<CustomerService> inStatus =
        (root, query, builder) -> builder.equal(root.get("status"), status);
    var found = services.findAll(inStatus.and(inScope()), page.toPageable());
    Map<UUID, ServiceView> byId =
        views(found.getContent()).stream()
            .collect(Collectors.toMap(ServiceView::id, Function.identity()));
    return PageResponse.from(found, s -> byId.get(s.getId()));
  }

  // ---------------------------------------------------------------- helpers

  private static ConflictException alreadyHasPlan() {
    return new ConflictException(
        "SERVICE_ALREADY_EXISTS",
        "This customer already has this plan at this address (pending or active).");
  }

  private CustomerService visible(UUID serviceId) {
    Specification<CustomerService> byId =
        (root, query, builder) -> builder.equal(root.get("id"), serviceId);
    return services
        .findOne(byId.and(inScope()))
        .orElseThrow(() -> new NotFoundException("SERVICE_NOT_FOUND", "Service not found."));
  }

  private static Specification<CustomerService> inScope() {
    Set<UUID> branches = CurrentUser.current().branchesWith(READ);
    return BranchScopeSpecification.inBranches(branches);
  }

  /** Names every service's plan with one catalog call for the whole list. */
  private List<ServiceView> views(List<CustomerService> found) {
    Map<UUID, String> planNames =
        catalog
            .getVersions(found.stream().map(CustomerService::getPlanVersionId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(PlanVersionView::planVersionId, PlanVersionView::planName));
    return found.stream()
        .map(s ->
            new ServiceView(
                s.getId(),
                s.getServiceNumber(),
                s.getCustomerId(),
                s.getBranchId(),
                s.getAddressId(),
                s.getPlanVersionId(),
                s.getStatus(),
                planNames.get(s.getPlanVersionId()),
                s.getTermsPriceAmount(),
                s.getTermsCurrency(),
                s.getTermsBillingPeriod(),
                s.isTermsInstallationRequired(),
                s.isTermsPaymentRequired()))
        .toList();
  }

  /** {@code plan} names the plan; it may be missing if the version can no longer be read. */
  private ServiceResponse toResponse(CustomerService s, @Nullable PlanVersionView plan) {
    return new ServiceResponse(
        s.getId(),
        s.getServiceNumber(),
        s.getCustomerId(),
        s.getBranchId(),
        s.getAddressId(),
        s.getStatus(),
        new ServiceResponse.Terms(
            s.getPlanId(),
            plan == null ? null : plan.planName(),
            plan == null ? null : plan.versionNumber(),
            new ServiceResponse.Price(
                s.getTermsPriceAmount().toPlainString(), s.getTermsCurrency()),
            s.getTermsBillingPeriod(),
            s.getTermsContractMonths(),
            s.isTermsInstallationRequired(),
            s.isTermsPaymentRequired(),
            benefits(s)),
        s.getCreatedAt());
  }

  private Map<String, Object> benefits(CustomerService service) {
    return json.readValue(service.getTermsBenefits(), JSON_OBJECT);
  }
}
