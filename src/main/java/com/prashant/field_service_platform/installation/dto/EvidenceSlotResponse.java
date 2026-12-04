package com.prashant.field_service_platform.installation.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The slot, and (while the file is not yet uploaded) where and how to upload it. */
public record EvidenceSlotResponse(
    UUID id,
    UUID clientFileId,
    String kind,
    String contentType,
    long sizeBytes,
    String status,
    @Nullable String uploadUrl,
    @Nullable Map<String, String> uploadHeaders,
    @Nullable Instant uploadUrlExpiresAt) {}
