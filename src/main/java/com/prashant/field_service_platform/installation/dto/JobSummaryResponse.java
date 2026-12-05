package com.prashant.field_service_platform.installation.dto;

/** The office home's counters, for the caller's branches. */
public record JobSummaryResponse(
    long waitingForJob,
    long scheduled,
    long assigned,
    long inProgress,
    long completed,
    long cancelled,
    long reportsToReview) {}
