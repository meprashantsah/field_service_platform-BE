package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.installation.domain.CompletionSubmission;
import com.prashant.field_service_platform.installation.domain.InstallationDevice;
import com.prashant.field_service_platform.installation.domain.InstallationEvidence;
import com.prashant.field_service_platform.installation.domain.InstallationJob;
import com.prashant.field_service_platform.installation.domain.InstallationMaterial;
import com.prashant.field_service_platform.installation.dto.CompletionDetail;
import com.prashant.field_service_platform.installation.dto.CompletionResponse;
import com.prashant.field_service_platform.installation.repository.InstallationDeviceRepository;
import com.prashant.field_service_platform.installation.repository.InstallationEvidenceRepository;
import com.prashant.field_service_platform.installation.repository.InstallationMaterialRepository;
import com.prashant.field_service_platform.shared.storage.FileStorage;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Entities to responses. Loads the children of a whole page at once, three queries in all. */
@Component
@RequiredArgsConstructor
class CompletionMapper {

  private static final Duration DOWNLOAD_LINK = Duration.ofMinutes(5);

  private final InstallationDeviceRepository devices;
  private final InstallationMaterialRepository materials;
  private final InstallationEvidenceRepository evidence;
  private final FileStorage storage;

  CompletionResponse toResponse(CompletionSubmission submission, InstallationJob job) {
    return new CompletionResponse(
        submission.getId(),
        submission.getJobId(),
        submission.getSyncId(),
        submission.getStatus().name(),
        submission.getConflictReason() == null ? null : submission.getConflictReason().name(),
        submission.getConflictReason() == null
            ? null
            : submission.getConflictReason().explanation(),
        job.getStatus().name(),
        job.getVersion());
  }

  List<CompletionDetail> toDetails(Collection<CompletionSubmission> submissions) {
    List<UUID> ids = submissions.stream().map(CompletionSubmission::getId).toList();
    Map<UUID, List<InstallationDevice>> deviceRows =
        devices.findBySubmissionIdIn(ids).stream()
            .collect(Collectors.groupingBy(InstallationDevice::getSubmissionId));
    Map<UUID, List<InstallationMaterial>> materialRows =
        materials.findBySubmissionIdIn(ids).stream()
            .collect(Collectors.groupingBy(InstallationMaterial::getSubmissionId));
    Map<UUID, List<InstallationEvidence>> evidenceRows =
        evidence.findBySubmissionIdIn(ids).stream()
            .collect(Collectors.groupingBy(InstallationEvidence::getSubmissionId));

    return submissions.stream()
        .map(s ->
            toDetail(
                s,
                deviceRows.getOrDefault(s.getId(), List.of()),
                materialRows.getOrDefault(s.getId(), List.of()),
                evidenceRows.getOrDefault(s.getId(), List.of())))
        .toList();
  }

  private CompletionDetail toDetail(
      CompletionSubmission s,
      List<InstallationDevice> deviceRows,
      List<InstallationMaterial> materialRows,
      List<InstallationEvidence> evidenceRows) {
    return new CompletionDetail(
        s.getId(),
        s.getJobId(),
        s.getEngineerId(),
        s.getSyncId(),
        s.getBaseVersion(),
        s.getStatus().name(),
        s.getConflictReason() == null ? null : s.getConflictReason().name(),
        s.getConflictReason() == null ? null : s.getConflictReason().explanation(),
        s.getCompletedAtClient(),
        s.getReceivedAt(),
        s.getNotes(),
        s.getResolvedBy(),
        s.getResolvedAt(),
        s.getResolutionNote(),
        deviceRows.stream()
            .map(d ->
                new CompletionDetail.DeviceView(
                    d.getDeviceType(),
                    d.getManufacturer(),
                    d.getModel(),
                    d.getSerialNumber(),
                    d.getMacAddress(),
                    d.getAction().name()))
            .toList(),
        materialRows.stream()
            .map(m ->
                new CompletionDetail.MaterialView(
                    m.getItemCode(), m.getDescription(), m.getQuantity(), m.getUnit()))
            .toList(),
        evidenceRows.stream()
            .map(e ->
                new CompletionDetail.EvidenceView(
                    e.getId(),
                    e.getKind().name(),
                    e.getContentType(),
                    e.getSizeBytes(),
                    e.getStatus().name(),
                    e.isUploaded()
                        ? storage.presignDownload(e.getStorageKey(), DOWNLOAD_LINK).toString()
                        : null))
            .toList());
  }
}
