package com.prashant.field_service_platform.catalog.controller;

import com.prashant.field_service_platform.catalog.dto.CreatePlanRequest;
import com.prashant.field_service_platform.catalog.dto.PlanDetailResponse;
import com.prashant.field_service_platform.catalog.dto.PlanResponse;
import com.prashant.field_service_platform.catalog.dto.PlanTermsRequest;
import com.prashant.field_service_platform.catalog.service.CatalogService;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Plans: what can be sold (everyone), and creating and publishing them (admin). */
@RestController
@RequestMapping("/api/v1/plans")
@RequiredArgsConstructor
class PlanController implements PlanApi {

  private final CatalogService service;

  @Override
  @PreAuthorize("hasAuthority('plan:read')")
  @GetMapping
  public List<PlanResponse> list() {
    return service.listPlans();
  }

  @Override
  @PreAuthorize("hasAuthority('plan:manage')")
  @GetMapping("/all")
  public PageResponse<PlanDetailResponse> listAll(
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return service.listAll(page, size);
  }

  @Override
  @PreAuthorize("hasAuthority('plan:manage')")
  @GetMapping("/{planId}")
  public PlanDetailResponse get(@PathVariable UUID planId) {
    return service.get(planId);
  }

  @Override
  @PreAuthorize("hasAuthority('plan:manage')")
  @PostMapping
  public ResponseEntity<PlanDetailResponse> create(@Valid @RequestBody CreatePlanRequest request) {
    PlanDetailResponse plan = service.create(request);
    return ResponseEntity.created(URI.create("/api/v1/plans/" + plan.planId())).body(plan);
  }

  @Override
  @PreAuthorize("hasAuthority('plan:manage')")
  @PutMapping("/{planId}/draft")
  public PlanDetailResponse saveDraft(
      @PathVariable UUID planId, @Valid @RequestBody PlanTermsRequest request) {
    return service.saveDraft(planId, request);
  }

  @Override
  @PreAuthorize("hasAuthority('plan:manage')")
  @PostMapping("/{planId}/draft/publish")
  public PlanDetailResponse publishDraft(@PathVariable UUID planId) {
    return service.publishDraft(planId);
  }
}
