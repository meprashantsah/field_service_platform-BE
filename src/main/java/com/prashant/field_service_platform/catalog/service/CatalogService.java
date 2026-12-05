package com.prashant.field_service_platform.catalog.service;

import com.prashant.field_service_platform.catalog.domain.PlanTerms;
import com.prashant.field_service_platform.catalog.dto.CreatePlanRequest;
import com.prashant.field_service_platform.catalog.dto.PlanDetailResponse;
import com.prashant.field_service_platform.catalog.dto.PlanResponse;
import com.prashant.field_service_platform.catalog.dto.PlanTermsRequest;
import com.prashant.field_service_platform.catalog.facade.CatalogFacade;
import com.prashant.field_service_platform.catalog.facade.PlanVersionView;
import com.prashant.field_service_platform.catalog.repository.CatalogRepository;
import com.prashant.field_service_platform.catalog.repository.CatalogRepository.PlanRow;
import com.prashant.field_service_platform.catalog.repository.CatalogRepository.VersionRow;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CatalogService implements CatalogFacade {

  private static final TypeReference<Map<String, Object>> BENEFITS = new TypeReference<>() {};

  private final CatalogRepository plans;
  private final JsonMapper json;
  private final AuditPort audit;
  private final Clock clock;

  /** The plans that can be sold today, as the API shows them. */
  public List<PlanResponse> listPlans() {
    return currentPlans().stream()
        .map(view -> PlanResponse.from(view, json.readValue(view.benefitsJson(), BENEFITS)))
        .toList();
  }

  // ---------------------------------------------------------------- plan management (admin)

  public PageResponse<PlanDetailResponse> listAll(@Nullable Integer page, @Nullable Integer size) {
    PageQuery paging = PageQuery.parse(page, size, Sort.by("name"));
    List<PlanRow> rows = plans.findPlans(paging.size(), (long) paging.page() * paging.size());
    long total = plans.countPlans();
    Map<UUID, List<VersionRow>> versions = versionsOf(rows);
    return PageResponse.from(
        new PageImpl<>(rows, paging.toPageable(), total),
        row -> detail(row, versions.getOrDefault(row.id(), List.of())));
  }

  public PlanDetailResponse get(UUID planId) {
    return detail(find(planId));
  }

  @Transactional
  public PlanDetailResponse create(CreatePlanRequest request) {
    UUID planId;
    try {
      planId =
          plans.insertPlan(
              request.code(), request.name().trim(), blankToNull(request.description()));
    } catch (DataIntegrityViolationException e) { // unique code, also for concurrent requests
      throw new ConflictException("PLAN_CODE_EXISTS", "A plan with this code already exists.");
    }
    plans.insertDraft(planId, terms(request.terms()), CurrentUser.current().userId());
    record(
        "catalog.plan.created",
        planId,
        Map.of("code", request.code(), "name", request.name().trim()));
    return detail(find(planId));
  }

  /** Creates the plan's draft (the next version) or replaces the draft it already has. */
  @Transactional
  public PlanDetailResponse saveDraft(UUID planId, PlanTermsRequest request) {
    PlanRow plan = find(planId);
    if (!"ACTIVE".equals(plan.status())) {
      throw new ConflictException("PLAN_RETIRED", "A retired plan cannot get new versions.");
    }
    PlanTerms terms = terms(request);
    UUID by = CurrentUser.current().userId();
    if (!plans.updateDraft(planId, terms, by)) {
      try {
        plans.insertDraft(planId, terms, by);
      } catch (DataIntegrityViolationException e) { // a concurrent request made the draft first
        throw new ConflictException("PLAN_DRAFT_CONFLICT", "The plan changed; try again.");
      }
    }
    plans.touch(planId, clock.instant());
    PlanDetailResponse saved = detail(plan);
    record("catalog.plan.draft-saved", planId, planSummary(plan, saved));
    return saved;
  }

  /** Freezes the draft as the plan's newest version; from now on it is what gets sold. */
  @Transactional
  public PlanDetailResponse publishDraft(UUID planId) {
    PlanRow plan = find(planId);
    Instant now = clock.instant();
    if (!plans.publishDraft(planId, LocalDate.ofInstant(now, ZoneOffset.UTC), now)) {
      throw new ConflictException("NO_DRAFT_TO_PUBLISH", "The plan has no draft to publish.");
    }
    plans.touch(planId, now);
    PlanDetailResponse published = detail(plan);
    record("catalog.plan.version-published", planId, planSummary(plan, published));
    return published;
  }

  // ---------------------------------------------------------------- facade for other modules

  @Override
  public List<PlanVersionView> currentPlans() {
    return plans.findCurrent();
  }

  @Override
  public PlanVersionView getVersion(UUID planId, int versionNumber) {
    return plans
        .find(planId, versionNumber)
        .orElseThrow(() -> new NotFoundException("PLAN_NOT_FOUND", "Plan not found."));
  }

  @Override
  public List<PlanVersionView> getVersions(Collection<UUID> planVersionIds) {
    return planVersionIds.isEmpty() ? List.of() : plans.findAllById(planVersionIds);
  }

  // ---------------------------------------------------------------- helpers

  private PlanRow find(UUID planId) {
    return plans
        .findPlan(planId)
        .orElseThrow(() -> new NotFoundException("PLAN_NOT_FOUND", "Plan not found."));
  }

  private Map<UUID, List<VersionRow>> versionsOf(List<PlanRow> rows) {
    if (rows.isEmpty()) {
      return Map.of();
    }
    return plans.findVersions(rows.stream().map(PlanRow::id).toList()).stream()
        .collect(Collectors.groupingBy(VersionRow::planId));
  }

  private PlanDetailResponse detail(PlanRow plan) {
    return detail(plan, versionsOf(List.of(plan)).getOrDefault(plan.id(), List.of()));
  }

  private PlanDetailResponse detail(PlanRow plan, List<VersionRow> versions) {
    return new PlanDetailResponse(
        plan.id(),
        plan.code(),
        plan.name(),
        plan.description(),
        plan.status(),
        versions.stream().map(this::toResponse).toList());
  }

  private PlanDetailResponse.Version toResponse(VersionRow v) {
    return new PlanDetailResponse.Version(
        v.versionNumber(),
        v.status(),
        new PlanResponse.Price(v.price().toPlainString(), v.currency()),
        v.billingPeriod(),
        v.contractMonths(),
        v.installationRequired(),
        v.paymentRequired(),
        json.readValue(v.benefits(), BENEFITS),
        v.effectiveFrom(),
        v.publishedAt());
  }

  private PlanTerms terms(PlanTermsRequest request) {
    return new PlanTerms(
        request.price(),
        request.currency(),
        request.billingPeriod().name(),
        request.contractMonths() == null ? 0 : request.contractMonths(),
        !Boolean.FALSE.equals(request.installationRequired()),
        !Boolean.FALSE.equals(request.paymentRequired()),
        json.writeValueAsString(request.benefits() == null ? Map.of() : request.benefits()));
  }

  /** The plan's name and code, and the version just written (the newest one). */
  private static Map<String, Object> planSummary(PlanRow plan, PlanDetailResponse detail) {
    return Map.of(
        "code", plan.code(),
        "name", plan.name(),
        "version", detail.versions().getFirst().versionNumber());
  }

  private void record(String action, UUID planId, Map<String, Object> summary) {
    audit.record(
        AuditEntry.builder()
            .action(action)
            .entityType("Plan")
            .entityId(planId)
            .summary(summary)
            .build());
  }

  private static @Nullable String blankToNull(@Nullable String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
