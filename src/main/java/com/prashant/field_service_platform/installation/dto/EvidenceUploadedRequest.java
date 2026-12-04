package com.prashant.field_service_platform.installation.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** The SHA-256 the device computed over the file it uploaded. */
public record EvidenceUploadedRequest(
    @NotNull @Pattern(regexp = "[0-9a-fA-F]{64}", message = "must be 64 hex characters")
        String sha256) {}
