package com.prashant.field_service_platform.installation.service;

import com.prashant.field_service_platform.installation.dto.BatchCompletionRequest;
import com.prashant.field_service_platform.installation.dto.BatchCompletionResponse;
import com.prashant.field_service_platform.shared.error.ApplicationException;
import com.prashant.field_service_platform.shared.web.Problems;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Runs each completion as its own transaction, in order, so one bad item never blocks the others.
 * Deliberately not {@code @Transactional}: a failure rolls back only that item.
 */
@Service
@RequiredArgsConstructor
public class BatchCompletionService {

  private final CompletionService completions;

  public BatchCompletionResponse submit(BatchCompletionRequest request) {
    List<BatchCompletionResponse.Item> results = new ArrayList<>();
    for (BatchCompletionRequest.Item item : request.items()) {
      results.add(submitOne(item));
    }
    return new BatchCompletionResponse(results);
  }

  private BatchCompletionResponse.Item submitOne(BatchCompletionRequest.Item item) {
    try {
      CompletionService.Outcome outcome = completions.submit(item.jobId(), item.completion());
      return new BatchCompletionResponse.Item(
          item.jobId(),
          item.completion().syncId(),
          outcome.httpStatus().value(),
          outcome.result(),
          outcome.needsReview() ? "COMPLETION_NEEDS_REVIEW" : null,
          null);
    } catch (ApplicationException e) {
      return new BatchCompletionResponse.Item(
          item.jobId(),
          item.completion().syncId(),
          Problems.statusOf(e).value(),
          null,
          e.getCode(),
          e.getMessage());
    }
  }
}
