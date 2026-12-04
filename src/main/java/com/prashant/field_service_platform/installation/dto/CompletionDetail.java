package com.prashant.field_service_platform.installation.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A submission as the office sees it, with the work it contains. */
public record CompletionDetail(
    UUID id,
    UUID jobId,
    UUID engineerId,
    UUID syncId,
    long baseVersion,
    String status,
    @Nullable String conflictReason,
    @Nullable String conflictExplanation,
    Instant completedAtClient,
    Instant receivedAt,
    @Nullable String notes,
    @Nullable UUID resolvedBy,
    @Nullable Instant resolvedAt,
    @Nullable String resolutionNote,
    List<DeviceView> devices,
    List<MaterialView> materials,
    List<EvidenceView> evidence) {

  public record DeviceView(
      String deviceType,
      @Nullable String manufacturer,
      @Nullable String model,
      String serialNumber,
      @Nullable String macAddress,
      String action) {}

  public record MaterialView(
      String itemCode, @Nullable String description, BigDecimal quantity, String unit) {}

  /** {@code downloadUrl} is short-lived and only set once the file is confirmed. */
  public record EvidenceView(
      UUID id,
      String kind,
      String contentType,
      @Nullable Long sizeBytes,
      String status,
      @Nullable String downloadUrl) {}
}
