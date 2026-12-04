package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.dto.BatchCompletionRequest;
import com.prashant.field_service_platform.installation.dto.BatchCompletionResponse;
import com.prashant.field_service_platform.installation.service.BatchCompletionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The field app's catch-up call after being offline. */
@RestController
@RequestMapping("/api/v1/sync")
@RequiredArgsConstructor
class SyncController {

  private final BatchCompletionService service;

  /** Always 207; each item carries the status the single call would have returned. */
  @PostMapping("/installation-completions")
  @PreAuthorize("hasAuthority('installation:complete')")
  ResponseEntity<BatchCompletionResponse> completions(
      @Valid @RequestBody BatchCompletionRequest request) {
    return ResponseEntity.status(HttpStatus.MULTI_STATUS).body(service.submit(request));
  }
}
