package com.prashant.field_service_platform.installation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

/** Material used on site (cable, connectors). Written once with its submission. */
@Entity
@Table(name = "installation_material")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InstallationMaterial {

  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  @Column(name = "submission_id")
  private UUID submissionId;

  @Column(name = "item_code")
  private String itemCode;

  private @Nullable String description;

  private BigDecimal quantity;

  private String unit;

  @Column(name = "created_at")
  private Instant createdAt;

  public static InstallationMaterial of(
      UUID submissionId,
      String itemCode,
      @Nullable String description,
      BigDecimal quantity,
      String unit,
      Instant now) {
    InstallationMaterial material = new InstallationMaterial();
    material.submissionId = submissionId;
    material.itemCode = itemCode;
    material.description = description;
    material.quantity = quantity;
    material.unit = unit;
    material.createdAt = now;
    return material;
  }
}
