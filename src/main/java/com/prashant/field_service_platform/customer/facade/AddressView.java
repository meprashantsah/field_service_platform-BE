package com.prashant.field_service_platform.customer.facade;

import java.math.BigDecimal;
import java.util.UUID;
import lombok.Builder;

/** A service address, with everything an installation job needs to snapshot. */
@Builder
public record AddressView(
    UUID id,
    UUID customerId,
    UUID branchId,
    String label,
    String line1,
    String line2,
    String city,
    String state,
    String postalCode,
    String country,
    BigDecimal latitude,
    BigDecimal longitude,
    String accessNotes) {}
