package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.customer.AddressView;
import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.domain.JobStatus;
import com.prashant.field_service_platform.installation.dto.JobResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Entity to response, and the address to the JSON text stored on the job. */
@Component
@RequiredArgsConstructor
class JobMapper {

  private final JsonMapper json;

  JobResponse toResponse(InstallationJob job) {
    return response(job, true, null);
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
            job.getVersion(),
            true)
        : response(job, true, false);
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

  private JobResponse response(InstallationJob job, boolean withAddress, Boolean removed) {
    return new JobResponse(
        job.getId(),
        job.getJobNumber(),
        job.getServiceId(),
        job.getCustomerId(),
        job.getBranchId(),
        job.getStatus().name(),
        job.getAssignedEngineerId(),
        withAddress ? readSnapshot(job.getAddressSnapshot()) : null,
        job.getScheduledStart(),
        job.getScheduledEnd(),
        job.getCompletedAt(),
        job.getVersion(),
        removed);
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> readSnapshot(String value) {
    return json.readValue(value, Map.class);
  }

  private static void put(Map<String, Object> map, String key, Object value) {
    if (value != null) {
      map.put(key, value);
    }
  }
}
