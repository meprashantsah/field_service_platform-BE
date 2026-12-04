package com.prashant.field_service_platform.subscription.service;

import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.BranchScopeSpecification;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.subscription.ServiceView;
import com.prashant.field_service_platform.subscription.SubscriptionFacade;
import com.prashant.field_service_platform.subscription.domain.CustomerService;
import com.prashant.field_service_platform.subscription.repository.CustomerServiceRepository;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class SubscriptionService implements SubscriptionFacade {

  private static final String READ = "service:read";

  private final CustomerServiceRepository services;

  @Override
  public ServiceView getService(UUID serviceId) {
    Set<UUID> scope = CurrentUser.current().branchesWith(READ);
    Specification<CustomerService> byId =
        (root, query, builder) -> builder.equal(root.get("id"), serviceId);
    CustomerService s =
        services
            .findOne(byId.and(BranchScopeSpecification.inBranches(scope)))
            .orElseThrow(() -> new NotFoundException("SERVICE_NOT_FOUND", "Service not found."));
    return view(s);
  }

  @Override
  public PageResponse<ServiceView> findServices(String status, PageQuery page) {
    Specification<CustomerService> inStatus =
        (root, query, builder) -> builder.equal(root.get("status"), status);
    Specification<CustomerService> spec =
        inStatus.and(BranchScopeSpecification.inBranches(CurrentUser.current().branchesWith(READ)));
    return PageResponse.from(services.findAll(spec, page.toPageable()), SubscriptionService::view);
  }

  private static ServiceView view(CustomerService s) {
    return new ServiceView(
        s.getId(),
        s.getServiceNumber(),
        s.getCustomerId(),
        s.getBranchId(),
        s.getAddressId(),
        s.getPlanVersionId(),
        s.getStatus());
  }
}
