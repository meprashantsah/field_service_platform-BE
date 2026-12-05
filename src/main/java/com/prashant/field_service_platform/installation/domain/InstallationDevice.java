package com.prashant.field_service_platform.installation.domain;

import com.prashant.field_service_platform.installation.enums.DeviceAction;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

/** A device the engineer installed, replaced or removed. Written once with its submission. */
@Entity
@Table(name = "installation_device")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InstallationDevice {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  @Column(name = "submission_id")
  private UUID submissionId;

  @Column(name = "device_type")
  private String deviceType;

  private @Nullable String manufacturer;

  private @Nullable String model;

  @Column(name = "serial_number")
  private String serialNumber;

  @Column(name = "mac_address")
  private @Nullable String macAddress;

  @Enumerated(EnumType.STRING)
  private DeviceAction action;

  @Column(name = "created_at")
  private Instant createdAt;

  public static InstallationDevice of(
      UUID submissionId,
      String deviceType,
      @Nullable String manufacturer,
      @Nullable String model,
      String serialNumber,
      @Nullable String macAddress,
      DeviceAction action,
      Instant now) {
    InstallationDevice device = new InstallationDevice();
    device.submissionId = submissionId;
    device.deviceType = deviceType;
    device.manufacturer = manufacturer;
    device.model = model;
    device.serialNumber = serialNumber;
    device.macAddress = macAddress;
    device.action = action;
    device.createdAt = now;
    return device;
  }
}
