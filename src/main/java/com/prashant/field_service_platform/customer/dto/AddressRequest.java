package com.prashant.field_service_platform.customer.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

/** A service or installation address. */
public record AddressRequest(
    @NotBlank @Size(max = 60) String label,
    @NotBlank @Size(max = 200) String line1,
    @Nullable @Size(max = 200) String line2,
    @NotBlank @Size(max = 100) String city,
    @Nullable @Size(max = 100) String state,
    @NotBlank @Size(max = 20) String postalCode,
    @Nullable @Pattern(regexp = "^[A-Z]{2}$") String country,
    @Nullable @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
    @Nullable @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
    @Nullable @Size(max = 500) String accessNotes) {}
