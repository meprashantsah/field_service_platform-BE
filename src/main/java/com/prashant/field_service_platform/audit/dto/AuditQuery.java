package com.prashant.field_service_platform.audit.dto;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Filters for the audit list. All are optional and can only narrow the caller's scope. */
public record AuditQuery(
    @Nullable String entityType,
    @Nullable UUID entityId,
    @Nullable UUID actorId,
    @Nullable Instant from,
    @Nullable Instant to,
    @Nullable String cursor,
    int size) {}
