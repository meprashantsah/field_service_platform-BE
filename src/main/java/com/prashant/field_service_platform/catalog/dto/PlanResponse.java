package com.prashant.field_service_platform.catalog.dto;

import com.prashant.field_service_platform.catalog.facade.PlanVersionView;
import java.util.Map;
import java.util.UUID;

/** A plan as offered today: its newest published version. */
public record PlanResponse(
    UUID planId,
    String code,
    String name,
    int planVersionNumber,
    Price price,
    String billingPeriod,
    int contractMonths,
    boolean installationRequired,
    boolean paymentRequired,
    Map<String, Object> benefits) {

  public record Price(String amount, String currency) {}

  public static PlanResponse from(PlanVersionView view, Map<String, Object> benefits) {
    return new PlanResponse(
        view.planId(),
        view.planCode(),
        view.planName(),
        view.versionNumber(),
        new Price(view.price().toPlainString(), view.currency()),
        view.billingPeriod(),
        view.contractMonths(),
        view.installationRequired(),
        view.paymentRequired(),
        benefits);
  }
}
