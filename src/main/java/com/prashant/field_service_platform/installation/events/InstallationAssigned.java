package com.prashant.field_service_platform.installation.events;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A job was given to an engineer or moved between engineers. Ids only; dedupe on eventId. */
public record InstallationAssigned(
    UUID eventId,
    UUID jobId,
    UUID branchId,
    UUID engineerId,
    @Nullable UUID previousEngineerId,
    Instant occurredAt) {}
