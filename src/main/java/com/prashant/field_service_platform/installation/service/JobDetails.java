package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.customer.facade.CustomerFacade;
import com.prashant.field_service_platform.customer.facade.CustomerView;
import com.prashant.field_service_platform.identity.facade.IdentityFacade;
import com.prashant.field_service_platform.identity.facade.UserView;
import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.dto.JobResponse;
import com.prashant.field_service_platform.subscription.facade.ServiceView;
import com.prashant.field_service_platform.subscription.facade.SubscriptionFacade;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Looks up, for a whole list of jobs at once, the customers, services and engineers they refer to.
 * Each lookup is limited to what the caller may see, so a missing entry just means "not shown".
 */
@Component
@RequiredArgsConstructor
class JobDetails {

  private final CustomerFacade customers;
  private final SubscriptionFacade subscriptions;
  private final IdentityFacade identity;

  record Lookup(
      Map<UUID, CustomerView> customers, Map<UUID, ServiceView> services, Map<UUID, String> users) {

    @Nullable CustomerView customer(UUID id) {
      return customers.get(id);
    }

    @Nullable ServiceView service(UUID id) {
      return services.get(id);
    }

    @Nullable String userName(@Nullable UUID id) {
      return id == null ? null : users.get(id);
    }
  }

  Lookup of(Collection<InstallationJob> jobs, Collection<UUID> otherUserIds) {
    Set<UUID> userIds = new HashSet<>(otherUserIds);
    jobs.stream()
        .map(InstallationJob::getAssignedEngineerId)
        .filter(id -> id != null)
        .forEach(userIds::add);
    return new Lookup(
        customers
            .getCustomers(jobs.stream().map(InstallationJob::getCustomerId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(CustomerView::id, Function.identity())),
        subscriptions
            .getServices(jobs.stream().map(InstallationJob::getServiceId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(ServiceView::id, Function.identity())),
        identity.getUsers(userIds).stream()
            .collect(Collectors.toMap(UserView::id, UserView::fullName)));
  }

  static JobResponse.@Nullable CustomerSummary customerSummary(@Nullable CustomerView c) {
    return c == null
        ? null
        : new JobResponse.CustomerSummary(c.fullName(), c.phone(), c.customerNumber());
  }

  static JobResponse.@Nullable ServiceSummary serviceSummary(@Nullable ServiceView s) {
    return s == null
        ? null
        : new JobResponse.ServiceSummary(
            s.serviceNumber(),
            s.planName(),
            s.priceAmount().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(),
            s.currency(),
            s.billingPeriod(),
            s.installationRequired(),
            s.paymentRequired());
  }
}
