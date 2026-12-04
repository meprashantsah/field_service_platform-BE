package com.prashant.field_service_platform.installation.dto;

import java.time.Instant;
import java.util.List;

/**
 * The engineer's pull. Keep {@code serverTime} and send it back as the next {@code updatedSince}.
 */
public record MyJobsResponse(
    Instant serverTime,
    List<JobResponse> items,
    int page,
    int size,
    long totalItems,
    int totalPages) {}
