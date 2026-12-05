package com.prashant.field_service_platform.audit.dto;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * Filters for the audit list. All are optional and can only narrow the caller's scope. {@code size}
 * defaults to 20 (max 100); {@code cursor} is the opaque value from the previous page.
 */
public record AuditQuery(
    @Nullable String entityType,
    @Nullable UUID entityId,
    @Nullable UUID actorId,
    @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
    @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
    @Nullable String cursor,
    @Nullable Integer size) {}
