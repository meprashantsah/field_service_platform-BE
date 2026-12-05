package com.prashant.field_service_platform.catalog.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A plan with every version, newest first (what the admin manages). */
public record PlanDetailResponse(
    UUID planId,
    String code,
    String name,
    @Nullable String description,
    String status,
    List<Version> versions) {

  /** One version: DRAFT (editable), PUBLISHED (frozen) or RETIRED. */
  public record Version(
      int versionNumber,
      String status,
      PlanResponse.Price price,
      String billingPeriod,
      int contractMonths,
      boolean installationRequired,
      boolean paymentRequired,
      Map<String, Object> benefits,
      @Nullable LocalDate effectiveFrom,
      @Nullable Instant publishedAt) {}
}
