package com.prashant.field_service_platform.catalog.domain;

import java.math.BigDecimal;

/** Commercial terms of a plan version, with defaults applied; what the repository stores. */
public record PlanTerms(
    BigDecimal price,
    String currency,
    String billingPeriod,
    int contractMonths,
    boolean installationRequired,
    boolean paymentRequired,
    String benefitsJson) {}
