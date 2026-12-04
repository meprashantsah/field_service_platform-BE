package com.prashant.field_service_platform.audit.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record AuditRecordView(
    UUID id,
    Instant occurredAt,
    @Nullable UUID actorId,
    @Nullable String actorRole,
    @Nullable UUID branchId,
    String action,
    String entityType,
    @Nullable UUID entityId,
    String outcome,
    Map<String, Object> summary,
    @Nullable String traceId) {}
