package com.prashant.field_service_platform.installation.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Several completions in one call, handled one by one in the order given. */
public record BatchCompletionRequest(
    @NotNull @Size(min = 1, max = 50) List<@NotNull @Valid Item> items) {

  public record Item(@NotNull UUID jobId, @NotNull @Valid CompletionRequest completion) {}
}
