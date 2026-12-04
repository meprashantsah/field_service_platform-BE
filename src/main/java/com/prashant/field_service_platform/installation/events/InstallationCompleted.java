package com.prashant.field_service_platform.installation.events;

import java.time.Instant;
import java.util.UUID;

/**
 * A job was completed (applied at once, or approved by the office). Ids only; dedupe on eventId.
 */
public record InstallationCompleted(
    UUID eventId,
    UUID jobId,
    UUID serviceId,
    UUID branchId,
    UUID submissionId,
    UUID engineerId,
    Instant occurredAt) {}
