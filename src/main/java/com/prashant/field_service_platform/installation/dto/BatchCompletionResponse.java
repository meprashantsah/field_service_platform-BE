package com.prashant.field_service_platform.installation.dto;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One result per item, in the same order. {@code status} is what the single call would return. */
public record BatchCompletionResponse(List<Item> results) {

  public record Item(
      UUID jobId,
      UUID syncId,
      int status,
      @Nullable CompletionResponse result,
      @Nullable String code,
      @Nullable String detail) {}
}
