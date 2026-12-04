package com.prashant.field_service_platform.installation.domain;

/**
 * Where a completion submission stands. APPLIED and APPROVED are the two ways a submission takes
 * effect; the database allows only one of them per job.
 */
public enum SubmissionStatus {
  APPLIED,
  NEEDS_REVIEW,
  APPROVED,
  REJECTED
}
