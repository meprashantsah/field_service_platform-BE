package com.prashant.field_service_platform.installation.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record AssignJobRequest(@NotNull UUID engineerId) {}
