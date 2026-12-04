package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.installation.InstallationFacade;
import com.prashant.field_service_platform.installation.JobStatusView;
import com.prashant.field_service_platform.installation.repository.InstallationJobRepository;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class InstallationFacadeService implements InstallationFacade {

  private final InstallationJobRepository jobs;

  @Override
  public Optional<JobStatusView> findJobForService(UUID serviceId) {
    CurrentUser user = CurrentUser.current();
    return jobs
        .findAll(
            JobSpecs.forService(serviceId)
                .and(JobSpecs.notCancelled())
                .and(JobSpecs.inBranchesWith(user, JobSpecs.READ)),
            PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "createdAt")))
        .stream()
        .findFirst()
        .map(job -> new JobStatusView(job.getId(), job.getJobNumber(), job.getStatus().name()));
  }
}
