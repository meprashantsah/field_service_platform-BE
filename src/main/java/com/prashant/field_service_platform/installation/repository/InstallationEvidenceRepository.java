package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.InstallationEvidence;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InstallationEvidenceRepository extends JpaRepository<InstallationEvidence, UUID> {

  Optional<InstallationEvidence> findByJobIdAndClientFileId(UUID jobId, UUID clientFileId);

  Optional<InstallationEvidence> findByIdAndJobId(UUID id, UUID jobId);

  List<InstallationEvidence> findAllByIdInAndJobId(Collection<UUID> ids, UUID jobId);

  List<InstallationEvidence> findBySubmissionIdIn(Collection<UUID> submissionIds);

  long countByJobId(UUID jobId);

  /**
   * Makes the slot unless this (job, client file) already has one, so a retried request finds the
   * slot the first one made; the unique constraint decides, not a check. Returns 1 if it was made.
   */
  @Modifying
  @Query(
      nativeQuery = true,
      value =
          """
          INSERT INTO installation_evidence
            (job_id, branch_id, client_file_id, kind, storage_key, content_type, size_bytes,
             status, uploaded_by, created_at)
          VALUES (:job, :branch, :file, :kind, :key, :type, :size, 'PENDING_UPLOAD', :by, :now)
          ON CONFLICT (job_id, client_file_id) DO NOTHING
          """)
  int insertIfAbsent(
      @Param("job") UUID jobId,
      @Param("branch") UUID branchId,
      @Param("file") UUID clientFileId,
      @Param("kind") String kind,
      @Param("key") String storageKey,
      @Param("type") String contentType,
      @Param("size") long sizeBytes,
      @Param("by") UUID uploadedBy,
      @Param("now") Instant now);

  /** Removes slots never confirmed since {@code cutoff}; returns the keys of their files. */
  @Query(
      nativeQuery = true,
      value =
          """
          DELETE FROM installation_evidence
          WHERE status = 'PENDING_UPLOAD' AND submission_id IS NULL AND created_at < :cutoff
          RETURNING storage_key
          """)
  List<String> deleteUnconfirmedBefore(@Param("cutoff") Instant cutoff);
}
