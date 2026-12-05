package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.installation.domain.InstallationEvidence;
import com.prashant.field_service_platform.installation.dto.EvidenceSlotRequest;
import com.prashant.field_service_platform.installation.dto.EvidenceSlotResponse;
import com.prashant.field_service_platform.installation.dto.EvidenceUploadedRequest;
import com.prashant.field_service_platform.installation.repository.InstallationEvidenceRepository;
import com.prashant.field_service_platform.shared.audit.AuditEntry;
import com.prashant.field_service_platform.shared.audit.AuditPort;
import com.prashant.field_service_platform.shared.error.BusinessRuleViolation;
import com.prashant.field_service_platform.shared.error.ConflictException;
import com.prashant.field_service_platform.shared.error.NotFoundException;
import com.prashant.field_service_platform.shared.security.CurrentUser;
import com.prashant.field_service_platform.shared.storage.FileStorage;
import com.prashant.field_service_platform.shared.storage.StoredObject;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Evidence files: register a slot, upload straight to object storage with a signed link, then
 * confirm. Storage is never called inside a database transaction, so each step here is a short
 * transaction, then the storage call, then (if needed) another short transaction.
 */
@Service
@RequiredArgsConstructor
public class EvidenceService {

  static final Duration UPLOAD_LINK = Duration.ofMinutes(15);
  static final int MAX_FILES_PER_JOB = 50;

  /** What the transaction hands to the storage step; not an entity. */
  private record Slot(
      UUID id,
      UUID clientFileId,
      String kind,
      String contentType,
      long sizeBytes,
      boolean uploaded,
      String storageKey) {}

  private final JobAccess access;
  private final InstallationEvidenceRepository evidence;
  private final FileStorage storage;
  private final AuditPort audit;
  private final TransactionTemplate tx;
  private final Clock clock;

  /** Safe to repeat: the same client file id returns the same slot and a fresh upload link. */
  public EvidenceSlotResponse register(UUID jobId, EvidenceSlotRequest request) {
    CurrentUser user = CurrentUser.current();
    Slot slot =
        Objects.requireNonNull(
            tx.execute(status -> {
              UUID branchId = access.requireEngineerOn(jobId, user);
              if (evidence.findByJobIdAndClientFileId(jobId, request.clientFileId()).isEmpty()
                  && evidence.countByJobId(jobId) >= MAX_FILES_PER_JOB) {
                throw new BusinessRuleViolation(
                    "TOO_MANY_EVIDENCE_FILES",
                    "A job can hold at most " + MAX_FILES_PER_JOB + " evidence files.");
              }
              boolean created =
                  evidence.insertIfAbsent(
                          jobId,
                          branchId,
                          request.clientFileId(),
                          request.kind().name(),
                          "evidence/" + branchId + "/" + jobId + "/" + UUID.randomUUID(),
                          request.contentType(),
                          request.sizeBytes(),
                          user.userId(),
                          clock.instant())
                      == 1;
              InstallationEvidence stored =
                  evidence.findByJobIdAndClientFileId(jobId, request.clientFileId()).orElseThrow();
              requireSameRequest(stored, request, user.userId());
              if (created) {
                record("installation.evidence.registered", stored);
              }
              return slotOf(stored);
            }));

    if (slot.uploaded()) {
      return response(slot, null, null);
    }
    String url =
        storage.presignUpload(slot.storageKey(), slot.contentType(), UPLOAD_LINK).toString();
    return response(
        slot, url, Map.of("Content-Type", slot.contentType()), clock.instant().plus(UPLOAD_LINK));
  }

  /**
   * Checks the stored file against what was promised (size, type) and the device's SHA-256, then
   * marks it uploaded. Safe to repeat.
   */
  public EvidenceSlotResponse confirm(
      UUID jobId, UUID evidenceId, EvidenceUploadedRequest request) {
    String sha256 = request.sha256();
    CurrentUser user = CurrentUser.current();
    Slot slot =
        Objects.requireNonNull(
            tx.execute(status -> {
              access.requireEngineerOn(jobId, user);
              return evidence
                  .findByIdAndJobId(evidenceId, jobId)
                  .filter(e -> e.getUploadedBy().equals(user.userId()))
                  .map(EvidenceService::slotOf)
                  .orElseThrow(() ->
                      new NotFoundException("EVIDENCE_NOT_FOUND", "Evidence file not found."));
            }));
    if (slot.uploaded()) {
      return response(slot, null, null);
    }

    StoredObject stored =
        storage
            .stat(slot.storageKey())
            .orElseThrow(() ->
                new BusinessRuleViolation(
                    "EVIDENCE_NOT_UPLOADED", "The file has not been uploaded."));
    if (stored.sizeBytes() != slot.sizeBytes()) {
      throw new BusinessRuleViolation(
          "EVIDENCE_SIZE_MISMATCH", "The uploaded file is not the size that was registered.");
    }
    if (stored.contentType() != null && !stored.contentType().equals(slot.contentType())) {
      throw new BusinessRuleViolation(
          "EVIDENCE_TYPE_MISMATCH", "The uploaded file is not the type that was registered.");
    }
    String actualSha256 = storage.sha256(slot.storageKey());
    if (!actualSha256.equalsIgnoreCase(sha256)) {
      throw new BusinessRuleViolation(
          "EVIDENCE_HASH_MISMATCH",
          "The uploaded file does not match its checksum. Upload it again.");
    }

    Slot confirmed =
        Objects.requireNonNull(
            tx.execute(status -> {
              InstallationEvidence e = evidence.findById(slot.id()).orElseThrow();
              if (!e.isUploaded()) {
                e.markUploaded(stored.sizeBytes(), actualSha256, clock.instant());
                evidence.save(e);
                record("installation.evidence.uploaded", e);
              }
              return slotOf(e);
            }));
    return response(confirmed, null, null);
  }

  private static void requireSameRequest(
      InstallationEvidence stored, EvidenceSlotRequest request, UUID userId) {
    boolean same =
        stored.getUploadedBy().equals(userId)
            && stored.getKind() == request.kind()
            && stored.getContentType().equals(request.contentType())
            && Objects.equals(stored.getSizeBytes(), request.sizeBytes());
    if (!same) {
      throw new ConflictException(
          "CLIENT_FILE_ID_REUSED", "This file id was already registered for a different file.");
    }
  }

  private static Slot slotOf(InstallationEvidence e) {
    return new Slot(
        e.getId(),
        e.getClientFileId(),
        e.getKind().name(),
        e.getContentType(),
        Objects.requireNonNull(e.getSizeBytes()),
        e.isUploaded(),
        e.getStorageKey());
  }

  private static EvidenceSlotResponse response(
      Slot slot, @Nullable String uploadUrl, @Nullable Map<String, String> headers) {
    return response(slot, uploadUrl, headers, null);
  }

  private static EvidenceSlotResponse response(
      Slot slot,
      @Nullable String uploadUrl,
      @Nullable Map<String, String> headers,
      @Nullable Instant expiresAt) {
    return new EvidenceSlotResponse(
        slot.id(),
        slot.clientFileId(),
        slot.kind(),
        slot.contentType(),
        slot.sizeBytes(),
        slot.uploaded() ? "UPLOADED" : "PENDING_UPLOAD",
        uploadUrl,
        headers,
        expiresAt);
  }

  private void record(String action, InstallationEvidence e) {
    audit.record(
        AuditEntry.builder()
            .action(action)
            .entityType("InstallationEvidence")
            .entityId(e.getId())
            .branchId(e.getBranchId())
            .summary(Map.of("jobId", e.getJobId().toString(), "kind", e.getKind().name()))
            .build());
  }
}
