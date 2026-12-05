package com.prashant.field_service_platform.subscription.facade;

import java.math.BigDecimal;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A service with the terms it was bought on. {@code planName} may be missing if the plan version
 * can no longer be read.
 */
public record ServiceView(
    UUID id,
    String serviceNumber,
    UUID customerId,
    UUID branchId,
    UUID addressId,
    UUID planVersionId,
    String status,
    @Nullable String planName,
    BigDecimal priceAmount,
    String currency,
    String billingPeriod,
    boolean installationRequired,
    boolean paymentRequired) {}
