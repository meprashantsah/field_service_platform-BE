package com.prashant.field_service_platform.installation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CancelJobRequest(@NotBlank @Size(min = 3, max = 500) String reason) {}
