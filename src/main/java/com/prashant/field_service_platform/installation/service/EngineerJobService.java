package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.domain.JobStatus;
import com.prashant.field_service_platform.installation.dto.JobResponse;
import com.prashant.field_service_platform.installation.dto.MyJobsResponse;
import com.prashant.field_service_platform.installation.repository.InstallationJobRepository;
import com.prashant.field_service_platform.installation.repository.JobAssignmentRepository;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The field engineer's view: only their own jobs, plus tombstones for jobs taken away. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EngineerJobService {

  // A change can commit just after a pull starts. Backing serverTime up a little means the next
  // pull sees it too; getting a job twice is harmless because the app stores jobs by id.
  private static final Duration OVERLAP = Duration.ofSeconds(5);

  private final InstallationJobRepository jobs;
  private final JobAssignmentRepository assignments;
  private final JobMapper mapper;
  private final Clock clock;

  /**
   * With no {@code updatedSince} (first pull) returns the jobs still to do. With it, returns what
   * changed since then, cancelled or reassigned jobs included as tombstones.
   */
  public MyJobsResponse myJobs(@Nullable Instant updatedSince, int page, int size) {
    CurrentUser user = CurrentUser.current();
    Set<UUID> branches = user.branchesWith(JobSpecs.READ_ASSIGNED);
    Instant serverTime = clock.instant().minus(OVERLAP);

    PageRequest pageable = PageRequest.of(page, size, Sort.by("updatedAt", "id"));
    Page<InstallationJob> result =
        updatedSince == null
            ? jobs.findActiveFor(
                user.userId(),
                branches,
                EnumSet.of(JobStatus.ASSIGNED, JobStatus.IN_PROGRESS),
                pageable)
            : jobs.findChangedFor(
                user.userId(),
                branches,
                updatedSince,
                assignments.findJobIdsUnassignedSince(user.userId(), updatedSince),
                pageable);

    List<JobResponse> items =
        result.getContent().stream().map(job -> mapper.toMyJob(job, user.userId())).toList();
    return new MyJobsResponse(
        serverTime,
        items,
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }
}
