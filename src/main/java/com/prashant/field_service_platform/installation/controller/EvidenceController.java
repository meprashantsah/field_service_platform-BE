package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.dto.EvidenceSlotRequest;
import com.prashant.field_service_platform.installation.dto.EvidenceSlotResponse;
import com.prashant.field_service_platform.installation.dto.EvidenceUploadedRequest;
import com.prashant.field_service_platform.installation.service.EvidenceService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Evidence uploads: register a file, send it straight to storage, then confirm it. */
@RestController
@RequestMapping("/api/v1/installation-jobs/{jobId}/evidence")
@RequiredArgsConstructor
class EvidenceController {

  private final EvidenceService service;

  /** Repeating the call with the same clientFileId returns the same slot (200). */
  @PostMapping
  @PreAuthorize("hasAuthority('installation:complete')")
  EvidenceSlotResponse register(
      @PathVariable UUID jobId, @Valid @RequestBody EvidenceSlotRequest request) {
    return service.register(jobId, request);
  }

  @PostMapping("/{evidenceId}/uploaded")
  @PreAuthorize("hasAuthority('installation:complete')")
  EvidenceSlotResponse uploaded(
      @PathVariable UUID jobId,
      @PathVariable UUID evidenceId,
      @Valid @RequestBody EvidenceUploadedRequest request) {
    return service.confirm(jobId, evidenceId, request.sha256());
  }
}
