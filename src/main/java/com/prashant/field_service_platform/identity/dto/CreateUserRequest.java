package com.prashant.field_service_platform.identity.dto;

import com.prashant.field_service_platform.identity.enums.StaffRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The password is a temporary one chosen by the administrator; it is hashed and never returned. */
public record CreateUserRequest(
    @NotBlank @Email @Size(max = 254) String email,
    @NotBlank @Size(max = 150) String fullName,
    @Nullable @Size(max = 32) String phone,
    @NotBlank @Size(min = 8, max = 72) String password,
    @NotNull UUID branchId,
    @NotNull StaffRole role) {}
