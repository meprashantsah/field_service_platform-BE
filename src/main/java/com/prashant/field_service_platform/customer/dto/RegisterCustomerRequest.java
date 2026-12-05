package com.prashant.field_service_platform.customer.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Registers a customer together with the first service address. */
public record RegisterCustomerRequest(
    @NotNull UUID branchId,
    @Nullable @Pattern(regexp = "INDIVIDUAL|BUSINESS") String type,
    @NotBlank @Size(min = 2, max = 200) String fullName,
    @Nullable @Email @Size(max = 254) String email,
    @NotBlank @Pattern(regexp = "^\\+?[0-9]{8,15}$") String phone,
    @NotNull @Valid AddressRequest address) {}
