package com.prashant.field_service_platform.installation.dto;

import java.util.UUID;

/** A service waiting for installation, as the "create job" picker shows it. */
public record PendingServiceResponse(
    UUID serviceId, String serviceNumber, UUID branchId, String customerName, boolean hasJob) {}
