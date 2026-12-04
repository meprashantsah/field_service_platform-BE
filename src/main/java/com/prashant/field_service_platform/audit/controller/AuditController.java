package com.prashant.field_service_platform.audit.controller;

import com.prashant.field_service_platform.audit.dto.AuditPage;
import com.prashant.field_service_platform.audit.dto.AuditQuery;
import com.prashant.field_service_platform.audit.service.AuditQueryService;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit-records")
@RequiredArgsConstructor
class AuditController {

  private final AuditQueryService queries;

  @GetMapping
  @PreAuthorize("hasAuthority('audit:read')")
  AuditPage list(
      @RequestParam(required = false) @Nullable String entityType,
      @RequestParam(required = false) @Nullable UUID entityId,
      @RequestParam(required = false) @Nullable UUID actorId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          @Nullable Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          @Nullable Instant to,
      @RequestParam(required = false) @Nullable String cursor,
      @RequestParam(defaultValue = "" + AuditQueryService.DEFAULT_SIZE) int size) {
    return queries.find(new AuditQuery(entityType, entityId, actorId, from, to, cursor, size));
  }
}
