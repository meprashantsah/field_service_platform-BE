package com.prashant.field_service_platform.installation.dto;

import com.prashant.field_service_platform.installation.domain.DeviceAction;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An engineer's completion of a job. The device makes {@code syncId} once, so every retry carries
 * the same one; {@code baseVersion} is the job version the engineer last saw.
 */
public record CompletionRequest(
    @NotNull UUID syncId,
    @NotNull @PositiveOrZero Long baseVersion,
    @NotNull Instant completedAtClient,
    @Size(max = 2000) @Nullable String notes,
    @Valid @Size(max = 50) List<Device> devices,
    @Valid @Size(max = 100) List<Material> materials,
    @Size(max = 30) List<@NotNull UUID> evidenceIds) {

  public CompletionRequest {
    devices = devices == null ? List.of() : devices;
    materials = materials == null ? List.of() : materials;
    evidenceIds = evidenceIds == null ? List.of() : evidenceIds;
  }

  public record Device(
      @NotBlank @Size(max = 40) String deviceType,
      @Size(max = 80) @Nullable String manufacturer,
      @Size(max = 80) @Nullable String model,
      @NotBlank @Pattern(regexp = "[A-Z0-9][A-Z0-9._/-]{2,99}", message = "invalid serial number")
          String serialNumber,
      @Pattern(
              regexp = "([0-9a-f]{2}:){5}[0-9a-f]{2}",
              message = "must look like 00:1a:2b:3c:4d:5e")
          @Nullable String macAddress,
      @Nullable DeviceAction action) {

    /** Serials compare upper-case and MACs lower-case, so spelling cannot hide a duplicate. */
    public Device {
      deviceType = deviceType == null ? null : deviceType.trim().toUpperCase(Locale.ROOT);
      serialNumber = serialNumber == null ? null : serialNumber.trim().toUpperCase(Locale.ROOT);
      macAddress = macAddress == null ? null : macAddress.trim().toLowerCase(Locale.ROOT);
      action = action == null ? DeviceAction.INSTALLED : action;
    }
  }

  public record Material(
      @NotBlank @Size(max = 60) String itemCode,
      @Size(max = 200) @Nullable String description,
      @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal quantity,
      @NotBlank @Size(max = 16) String unit) {}
}
