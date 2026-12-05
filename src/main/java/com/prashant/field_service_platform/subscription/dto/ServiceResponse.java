package com.prashant.field_service_platform.subscription.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A service with the terms it was bought on. */
public record ServiceResponse(
    UUID id,
    String serviceNumber,
    UUID customerId,
    UUID branchId,
    UUID addressId,
    String status,
    Terms terms,
    Instant createdAt) {

  public record Price(String amount, String currency) {}

  /** Copied from the plan version at purchase; later plan changes never alter it. */
  public record Terms(
      UUID planId,
      @Nullable String planName,
      @Nullable Integer planVersionNumber,
      Price price,
      String billingPeriod,
      int contractMonths,
      boolean installationRequired,
      boolean paymentRequired,
      Map<String, Object> benefits) {}
}
