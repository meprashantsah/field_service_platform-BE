package com.prashant.field_service_platform.installation.repository;

import com.prashant.field_service_platform.installation.domain.EvidenceKind;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Plain SQL for evidence slots. The insert ignores a repeat of the same (job, client file), so a
 * retried request finds the slot the first one made; the unique constraint decides, not a check.
 */
@Repository
@RequiredArgsConstructor
public class EvidenceSlotStore {

  private final JdbcClient jdbc;

  /** Returns true if this call made the slot. */
  public boolean insertIfAbsent(
      UUID jobId,
      UUID branchId,
      UUID clientFileId,
      EvidenceKind kind,
      String storageKey,
      String contentType,
      long sizeBytes,
      UUID uploadedBy,
      Instant now) {
    return jdbc.sql(
                """
                INSERT INTO installation_evidence
                  (job_id, branch_id, client_file_id, kind, storage_key, content_type, size_bytes,
                   status, uploaded_by, created_at)
                VALUES (:job, :branch, :file, :kind, :key, :type, :size, 'PENDING_UPLOAD', :by, :now)
                ON CONFLICT (job_id, client_file_id) DO NOTHING
                """)
            .param("job", jobId)
            .param("branch", branchId)
            .param("file", clientFileId)
            .param("kind", kind.name())
            .param("key", storageKey)
            .param("type", contentType)
            .param("size", sizeBytes)
            .param("by", uploadedBy)
            .param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
            .update()
        == 1;
  }

  /** Removes slots never confirmed since {@code cutoff}; returns the keys of their files. */
  public List<String> deleteUnconfirmedBefore(Instant cutoff) {
    return jdbc.sql(
            """
            DELETE FROM installation_evidence
            WHERE status = 'PENDING_UPLOAD' AND submission_id IS NULL AND created_at < :cutoff
            RETURNING storage_key
            """)
        .param("cutoff", OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC))
        .query(String.class)
        .list();
  }
}
