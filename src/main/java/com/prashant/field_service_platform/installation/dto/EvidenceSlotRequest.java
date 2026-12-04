package com.prashant.field_service_platform.installation.dto;

import com.prashant.field_service_platform.installation.domain.EvidenceKind;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/** Registers one file before it is uploaded. {@code clientFileId} is made on the device. */
public record EvidenceSlotRequest(
    @NotNull UUID clientFileId,
    @NotNull EvidenceKind kind,
    @NotNull
        @Pattern(
            regexp = "image/jpeg|image/png|application/pdf",
            message = "must be image/jpeg, image/png or application/pdf")
        String contentType,
    @NotNull @Positive @Max(EvidenceSlotRequest.MAX_BYTES) Long sizeBytes) {

  public static final long MAX_BYTES = 10L * 1024 * 1024;
}
