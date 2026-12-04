package com.prashant.field_service_platform.shared.paging;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/** Stable JSON shape for every paginated list endpoint. */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

  /** Converts a Spring Data page, mapping each element (entity or view -> response DTO). */
  public static <S, T> PageResponse<T> from(Page<S> page, Function<? super S, ? extends T> mapper) {
    return new PageResponse<>(
        page.getContent().stream().<T>map(mapper).toList(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages());
  }
}
