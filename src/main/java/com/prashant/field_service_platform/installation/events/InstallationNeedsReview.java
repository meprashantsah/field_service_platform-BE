package com.prashant.field_service_platform.installation.events;

import java.time.Instant;
import java.util.UUID;

/** A completion could not be applied and waits for the office. Ids only; dedupe on eventId. */
public record InstallationNeedsReview(
    UUID eventId,
    UUID jobId,
    UUID branchId,
    UUID submissionId,
    String conflictReason,
    Instant occurredAt) {}
