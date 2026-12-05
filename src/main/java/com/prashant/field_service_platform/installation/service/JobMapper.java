package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.customer.facade.AddressView;
import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.dto.JobResponse;
import com.prashant.field_service_platform.installation.enums.JobStatus;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Entity to response, and the address to the JSON text stored on the job. */
@Component
@RequiredArgsConstructor
class JobMapper {

  private final JsonMapper json;

  /** The job alone, for the engineer's own screens (no customer or plan details). */
  JobResponse toResponse(InstallationJob job) {
    return response(job, null, true, null);
  }

  /** The job with its customer, plan and engineer name, for the office. */
  JobResponse toResponse(InstallationJob job, JobDetails.Lookup details) {
    return response(job, details, true, null);
  }

  /**
   * One item of an engineer's pull. A job that was cancelled or taken away becomes a tombstone with
   * no address or schedule, so a previous engineer learns nothing more about it.
   */
  JobResponse toMyJob(InstallationJob job, UUID engineerId) {
    boolean removed =
        job.getStatus() == JobStatus.CANCELLED || !engineerId.equals(job.getAssignedEngineerId());
    return removed
        ? new JobResponse(
            job.getId(),
            job.getJobNumber(),
            null,
            null,
            null,
            job.getStatus().name(),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            job.getVersion(),
            true)
        : response(job, null, true, false);
  }

  String snapshotOf(AddressView address) {
    Map<String, Object> snapshot = new LinkedHashMap<>();
    put(snapshot, "label", address.label());
    put(snapshot, "line1", address.line1());
    put(snapshot, "line2", address.line2());
    put(snapshot, "city", address.city());
    put(snapshot, "state", address.state());
    put(snapshot, "postalCode", address.postalCode());
    put(snapshot, "country", address.country());
    put(snapshot, "latitude", address.latitude());
    put(snapshot, "longitude", address.longitude());
    put(snapshot, "accessNotes", address.accessNotes());
    return json.writeValueAsString(snapshot);
  }

  /** The address copied onto the job when it was created. */
  @SuppressWarnings("unchecked")
  Map<String, Object> addressOf(InstallationJob job) {
    return json.readValue(job.getAddressSnapshot(), Map.class);
  }

  private JobResponse response(
      InstallationJob job,
      JobDetails.@Nullable Lookup details,
      boolean withAddress,
      Boolean removed) {
    boolean cancelled = job.getStatus() == JobStatus.CANCELLED;
    return new JobResponse(
        job.getId(),
        job.getJobNumber(),
        job.getServiceId(),
        job.getCustomerId(),
        job.getBranchId(),
        job.getStatus().name(),
        job.getAssignedEngineerId(),
        details == null ? null : details.userName(job.getAssignedEngineerId()),
        details == null ? null : JobDetails.customerSummary(details.customer(job.getCustomerId())),
        details == null ? null : JobDetails.serviceSummary(details.service(job.getServiceId())),
        withAddress ? addressOf(job) : null,
        job.getScheduledStart(),
        job.getScheduledEnd(),
        job.getCompletedAt(),
        job.getCancelReason(),
        cancelled ? job.getUpdatedAt() : null,
        job.getVersion(),
        removed);
  }

  private static void put(Map<String, Object> map, String key, Object value) {
    if (value != null) {
      map.put(key, value);
    }
  }
}
