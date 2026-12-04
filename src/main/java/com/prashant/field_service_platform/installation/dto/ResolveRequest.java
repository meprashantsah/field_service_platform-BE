package com.prashant.field_service_platform.installation.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

public record ResolveRequest(@NotNull Decision decision, @Size(max = 500) @Nullable String note) {

  public enum Decision {
    APPROVE,
    REJECT
  }
}
