package com.prashant.field_service_platform.installation.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A service waiting for installation, with what the office needs to pick the right one: who it is
 * for, the plan, and the address the engineer will go to.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PendingServiceResponse(
    UUID serviceId,
    String serviceNumber,
    UUID branchId,
    UUID customerId,
    String customerName,
    @Nullable String customerPhone,
    @Nullable String planName,
    String priceAmount,
    String currency,
    String billingPeriod,
    boolean paymentRequired,
    @Nullable Address address,
    boolean hasJob) {

  public record Address(
      String label,
      String line1,
      @Nullable String line2,
      String city,
      @Nullable String state,
      String postalCode,
      @Nullable String accessNotes) {}
}
