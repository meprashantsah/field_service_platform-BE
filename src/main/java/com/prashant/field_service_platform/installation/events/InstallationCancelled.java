package com.prashant.field_service_platform.installation.events;

import java.time.Instant;
import java.util.UUID;

/** A job was cancelled. Ids only; dedupe on eventId. */
public record InstallationCancelled(
    UUID eventId, UUID jobId, UUID serviceId, UUID branchId, Instant occurredAt) {}
