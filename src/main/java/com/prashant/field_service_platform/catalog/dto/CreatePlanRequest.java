package com.prashant.field_service_platform.catalog.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

/** A new plan with the terms of its first (draft) version. */
public record CreatePlanRequest(
    @NotBlank
        @Pattern(regexp = "[A-Z0-9][A-Z0-9-]{1,39}", message = "use capitals, digits and dashes")
        String code,
    @NotBlank @Size(max = 150) String name,
    @Nullable @Size(max = 1000) String description,
    @NotNull @Valid PlanTermsRequest terms) {}
