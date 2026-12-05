package com.prashant.field_service_platform.installation.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A job as the API shows it. Empty fields are left out of the JSON. {@code removed} is only set on
 * the engineer's pull; a removed job (a tombstone) carries just id, number, status and version.
 * {@code customer}, {@code service} and {@code assignedEngineerName} are filled for the office, and
 * only for what the caller may see.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record JobResponse(
    UUID id,
    String jobNumber,
    @Nullable UUID serviceId,
    @Nullable UUID customerId,
    @Nullable UUID branchId,
    String status,
    @Nullable UUID assignedEngineerId,
    @Nullable String assignedEngineerName,
    @Nullable CustomerSummary customer,
    @Nullable ServiceSummary service,
    @Nullable Map<String, Object> addressSnapshot,
    @Nullable Instant scheduledStart,
    @Nullable Instant scheduledEnd,
    @Nullable Instant completedAt,
    @Nullable String cancelReason,
    @Nullable Instant cancelledAt,
    long version,
    @Nullable Boolean removed) {

  public record CustomerSummary(String name, String phone, String number) {}

  /** The plan and price as bought, and whether the plan needs installation and payment. */
  public record ServiceSummary(
      String number,
      @Nullable String planName,
      String priceAmount,
      String currency,
      String billingPeriod,
      boolean installationRequired,
      boolean paymentRequired) {}
}
