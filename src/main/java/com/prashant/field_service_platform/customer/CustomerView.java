package com.prashant.field_service_platform.customer;

import java.util.UUID;

public record CustomerView(
    UUID id,
    String customerNumber,
    UUID branchId,
    String fullName,
    String email,
    String phone,
    String status) {}
