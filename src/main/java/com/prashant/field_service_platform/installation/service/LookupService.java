package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.customer.CustomerFacade;
import com.prashant.field_service_platform.customer.CustomerView;
import com.prashant.field_service_platform.identity.IdentityFacade;
import com.prashant.field_service_platform.installation.dto.EngineerResponse;
import com.prashant.field_service_platform.installation.dto.PendingServiceResponse;
import com.prashant.field_service_platform.installation.repository.InstallationJobRepository;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.subscription.ServiceView;
import com.prashant.field_service_platform.subscription.SubscriptionFacade;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the office needs to fill in "create job" and "assign": waiting services and engineers. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LookupService {

  private final SubscriptionFacade subscriptions;
  private final CustomerFacade customers;
  private final IdentityFacade identity;
  private final InstallationJobRepository jobs;

  public PageResponse<PendingServiceResponse> pendingServices(PageQuery page) {
    PageResponse<ServiceView> services = subscriptions.findServices("PENDING", page);
    List<ServiceView> items = services.items();
    Map<UUID, String> names =
        customers
            .getCustomers(items.stream().map(ServiceView::customerId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(CustomerView::id, CustomerView::fullName));
    Set<UUID> withJob =
        items.isEmpty()
            ? Set.of()
            : jobs.findServiceIdsWithJob(items.stream().map(ServiceView::id).toList());

    List<PendingServiceResponse> rows =
        items.stream()
            .map(s ->
                new PendingServiceResponse(
                    s.id(),
                    s.serviceNumber(),
                    s.branchId(),
                    names.getOrDefault(s.customerId(), "—"),
                    withJob.contains(s.id())))
            .toList();
    return new PageResponse<>(
        rows, services.page(), services.size(), services.totalItems(), services.totalPages());
  }

  /** Engineers of one branch; a branch the caller cannot manage is "not found". */
  public List<EngineerResponse> engineers(UUID branchId) {
    if (!CurrentUser.current().branchesWith(JobSpecs.MANAGE).contains(branchId)) {
      throw new NotFoundException("BRANCH_NOT_FOUND", "Branch not found.");
    }
    return identity.findUsersWith(branchId, InstallationJobService.ENGINEER_PERMISSION).stream()
        .map(user -> new EngineerResponse(user.id(), user.fullName()))
        .toList();
  }
}
