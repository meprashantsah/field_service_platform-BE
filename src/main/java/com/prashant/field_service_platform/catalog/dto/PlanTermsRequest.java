package com.prashant.field_service_platform.catalog.dto;

import com.prashant.field_service_platform.catalog.enums.BillingPeriod;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** The commercial terms of one plan version. */
public record PlanTermsRequest(
    @NotNull @DecimalMin("0") @Digits(integer = 15, fraction = 4) BigDecimal price,
    @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO-4217 code such as INR")
        String currency,
    @NotNull BillingPeriod billingPeriod,
    @Nullable @Min(0) @Max(120) Integer contractMonths,
    @Nullable Boolean installationRequired,
    @Nullable Boolean paymentRequired,
    @Nullable Map<String, Object> benefits) {}
