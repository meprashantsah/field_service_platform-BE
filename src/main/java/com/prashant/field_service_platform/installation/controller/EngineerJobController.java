package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.installation.dto.MyJobsResponse;
import com.prashant.field_service_platform.installation.service.EngineerJobService;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The field app's endpoint. Job detail is shared with the office controller (own jobs only). */
@RestController
@RequestMapping("/api/v1/engineer/installation-jobs")
@RequiredArgsConstructor
class EngineerJobController {

  private final EngineerJobService service;

  @GetMapping
  @PreAuthorize("hasAuthority('installation:read-assigned')")
  MyJobsResponse myJobs(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          @Nullable Instant updatedSince,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "" + PageQuery.DEFAULT_SIZE) int size) {
    PageParams.checkPaging(page, size);
    return service.myJobs(updatedSince, page, size);
  }
}
