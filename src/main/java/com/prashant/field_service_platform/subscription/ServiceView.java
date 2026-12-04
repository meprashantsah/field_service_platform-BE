package com.prashant.field_service_platform.subscription;

import java.util.UUID;

public record ServiceView(
    UUID id,
    String serviceNumber,
    UUID customerId,
    UUID branchId,
    UUID addressId,
    UUID planVersionId,
    String status) {}
