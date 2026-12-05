package com.prashant.field_service_platform.catalog.facade;

import java.math.BigDecimal;
import java.util.UUID;

/** One version of a plan with its commercial terms; what a service copies when it is bought. */
public record PlanVersionView(
    UUID planId,
    String planCode,
    String planName,
    UUID planVersionId,
    int versionNumber,
    String status,
    BigDecimal price,
    String currency,
    String billingPeriod,
    int contractMonths,
    boolean installationRequired,
    boolean paymentRequired,
    String benefitsJson) {}
