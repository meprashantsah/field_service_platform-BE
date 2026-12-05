package com.prashant.field_service_platform.installation.dto;

import com.prashant.field_service_platform.installation.enums.SubmissionStatus;
import org.springframework.http.HttpStatus;

/** What a submit did. {@code replayed}: this sync id was already stored, nothing new happened. */
public record CompletionOutcome(CompletionResponse result, boolean replayed) {

  public boolean needsReview() {
    return SubmissionStatus.NEEDS_REVIEW.name().equals(result.status());
  }

  /** 409 when parked for review (even on a replay), else 201 when new and 200 when replayed. */
  public HttpStatus httpStatus() {
    if (needsReview()) {
      return HttpStatus.CONFLICT;
    }
    return replayed ? HttpStatus.OK : HttpStatus.CREATED;
  }
}
