package com.prashant.field_service_platform.installation.dto;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What the engineer is told about a submission; stored and replayed for a repeated sync id. */
public record CompletionResponse(
    UUID submissionId,
    UUID jobId,
    UUID syncId,
    String status,
    @Nullable String conflictReason,
    @Nullable String message,
    String jobStatus,
    long jobVersion) {}
