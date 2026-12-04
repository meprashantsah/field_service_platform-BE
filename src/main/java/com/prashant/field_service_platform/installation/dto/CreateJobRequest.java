package com.prashant.field_service_platform.installation.dto;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record CreateJobRequest(
    @NotNull UUID serviceId, @Nullable Instant scheduledStart, @Nullable Instant scheduledEnd) {}
