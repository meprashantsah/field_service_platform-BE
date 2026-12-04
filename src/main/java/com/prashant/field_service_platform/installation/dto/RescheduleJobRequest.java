package com.prashant.field_service_platform.installation.dto;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record RescheduleJobRequest(
    @NotNull Instant scheduledStart, @NotNull Instant scheduledEnd) {}
