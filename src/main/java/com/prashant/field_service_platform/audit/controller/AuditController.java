package com.prashant.field_service_platform.audit.controller;

import com.prashant.field_service_platform.audit.dto.AuditPage;
import com.prashant.field_service_platform.audit.dto.AuditQuery;
import com.prashant.field_service_platform.audit.service.AuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit-records")
@RequiredArgsConstructor
class AuditController implements AuditApi {

  private final AuditService service;

  @Override
  @PreAuthorize("hasAuthority('audit:read')")
  @GetMapping
  public AuditPage list(AuditQuery query) {
    return service.find(query);
  }
}
