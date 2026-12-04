package com.prashant.field_service_platform.installation.domain;

/** Why a submission could not be applied and was parked for the office. */
public enum ConflictReason {
  JOB_CANCELLED("The job was cancelled by the office after your last sync."),
  JOB_REASSIGNED("The job was given to another engineer after your last sync."),
  JOB_CHANGED("The office changed the job after your last sync."),
  JOB_ALREADY_COMPLETED("The job was already completed.");

  private final String explanation;

  ConflictReason(String explanation) {
    this.explanation = explanation;
  }

  /** A sentence for the engineer; the stored work is kept for review in every case. */
  public String explanation() {
    return explanation + " Your submission and photos were kept for review.";
  }
}
