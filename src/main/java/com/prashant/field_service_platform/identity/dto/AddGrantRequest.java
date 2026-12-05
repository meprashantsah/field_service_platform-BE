package com.prashant.field_service_platform.identity.dto;

import com.prashant.field_service_platform.identity.enums.StaffRole;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record AddGrantRequest(@NotNull UUID branchId, @NotNull StaffRole role) {}
