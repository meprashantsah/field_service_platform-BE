package com.prashant.field_service_platform.installation.domain;

import com.prashant.field_service_platform.installation.enums.EvidenceKind;
import com.prashant.field_service_platform.installation.enums.EvidenceStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

/**
 * A photo, signature or document for a job. The file is in object storage; this is the slot that
 * says where, what was promised and whether the upload has been checked. The slot is created by the
 * repository (an insert that ignores a repeat), so this class only changes it afterwards.
 */
@Entity
@Table(name = "installation_evidence")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class InstallationEvidence {

  @Id private UUID id;

  @Column(name = "job_id")
  private UUID jobId;

  @Column(name = "branch_id")
  private UUID branchId;

  @Column(name = "submission_id")
  private @Nullable UUID submissionId;

  /** Chosen by the device so a retried request finds the same slot. */
  @Column(name = "client_file_id")
  private UUID clientFileId;

  @Enumerated(EnumType.STRING)
  private EvidenceKind kind;

  @Column(name = "storage_key")
  private String storageKey;

  @Column(name = "content_type")
  private String contentType;

  /** Promised at registration; checked against the stored file on confirmation. */
  @Column(name = "size_bytes")
  private @Nullable Long sizeBytes;

  @Column(name = "sha256")
  @JdbcTypeCode(SqlTypes.CHAR)
  private @Nullable String sha256;

  @Enumerated(EnumType.STRING)
  private EvidenceStatus status;

  @Column(name = "uploaded_by")
  private UUID uploadedBy;

  @Column(name = "created_at")
  private Instant createdAt;

  @Column(name = "uploaded_at")
  private @Nullable Instant uploadedAt;

  public boolean isUploaded() {
    return status == EvidenceStatus.UPLOADED;
  }

  /** The stored file matched what was promised (the caller checked). */
  public void markUploaded(long actualSize, String actualSha256, Instant now) {
    this.status = EvidenceStatus.UPLOADED;
    this.sizeBytes = actualSize;
    this.sha256 = actualSha256;
    this.uploadedAt = now;
  }

  public void linkTo(UUID submission) {
    this.submissionId = submission;
  }
}
