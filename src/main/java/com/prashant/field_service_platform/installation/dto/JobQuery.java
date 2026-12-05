package com.prashant.field_service_platform.installation.dto;

import com.prashant.field_service_platform.installation.enums.JobStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;

/** Filters, paging and sort of the office's job list. All optional; they only narrow the scope. */
public record JobQuery(
    @Nullable JobStatus status,
    @Nullable UUID engineerId,
    @Nullable UUID customerId,
    @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant scheduledFrom,
    @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant scheduledTo,
    @Nullable Integer page,
    @Nullable Integer size,
    @Nullable String sort,
    @Nullable Boolean desc) {}
