package com.prashant.field_service_platform.audit.dto;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** A page of records and the cursor for the next page ({@code null} on the last page). */
public record AuditPage(List<AuditRecordView> content, @Nullable String nextCursor) {}
