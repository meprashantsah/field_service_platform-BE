package com.prashant.field_service_platform.shared.audit;

import com.prashant.field_service_platform.shared.enums.AuditOutcome;
import java.util.Map;
import java.util.UUID;
import lombok.Builder;
import org.jspecify.annotations.Nullable;

/**
 * What a module wants recorded. Actor, trace id, IP and time are added by the audit module. The
 * summary holds a short before/after view, never secrets or raw personal data.
 */
@Builder
public record AuditEntry(
    String action,
    String entityType,
    @Nullable UUID entityId,
    @Nullable UUID branchId,
    @Nullable AuditOutcome outcome,
    @Nullable Map<String, Object> summary) {

  public AuditEntry {
    outcome = outcome == null ? AuditOutcome.SUCCESS : outcome;
    summary = summary == null ? Map.of() : summary;
  }
}
