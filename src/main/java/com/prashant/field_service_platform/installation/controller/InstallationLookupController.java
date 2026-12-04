package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.dto.EngineerResponse;
import com.prashant.field_service_platform.installation.dto.PendingServiceResponse;
import com.prashant.field_service_platform.installation.service.LookupService;
import com.prashant.field_service_platform.shared.paging.PageResponse;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Pickers for the office's create-job and assign forms. */
@RestController
@RequestMapping("/api/v1/installation-lookups")
@RequiredArgsConstructor
class InstallationLookupController {

  private final LookupService lookups;

  @GetMapping("/pending-services")
  @PreAuthorize("hasAuthority('installation:manage')")
  PageResponse<PendingServiceResponse> pendingServices(
      @RequestParam(required = false) @Nullable Integer page,
      @RequestParam(required = false) @Nullable Integer size) {
    return lookups.pendingServices(PageParams.forServices(page, size));
  }

  @GetMapping("/engineers")
  @PreAuthorize("hasAuthority('installation:manage')")
  List<EngineerResponse> engineers(@RequestParam UUID branchId) {
    return lookups.engineers(branchId);
  }
}
