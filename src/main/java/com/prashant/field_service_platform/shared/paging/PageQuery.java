package com.prashant.field_service_platform.shared.paging;

import com.prashant.field_service_platform.shared.error.InvalidRequestException;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Validated paging request: page index (0-based), size (default 20, max 100) and a sort that must
 * come from the endpoint's allow-list, so clients can never sort by arbitrary columns.
 */
public record PageQuery(int page, int size, Sort sort) {

  public static final int DEFAULT_SIZE = 20;
  public static final int MAX_SIZE = 100;

  public PageQuery {
    if (page < 0) {
      throw new IllegalArgumentException("page must be >= 0");
    }
    if (size < 1 || size > MAX_SIZE) {
      throw new IllegalArgumentException("size must be between 1 and " + MAX_SIZE);
    }
  }

  /**
   * Builds a query from raw request values.
   *
   * @param page 0-based page, {@code null} for the first
   * @param size page size, {@code null} for {@value #DEFAULT_SIZE}
   * @param sortProperty property to sort by, {@code null} for {@code defaultSort}
   * @param descending sort direction when {@code sortProperty} is given
   * @param allowedSorts the only properties the endpoint may sort by
   * @param defaultSort used when no sort is requested
   * @throws IllegalArgumentException on out-of-range values or a sort property not in the list
   */
  public static PageQuery of(
      @Nullable Integer page,
      @Nullable Integer size,
      @Nullable String sortProperty,
      boolean descending,
      Set<String> allowedSorts,
      Sort defaultSort) {
    Sort sort = defaultSort;
    if (sortProperty != null) {
      if (!allowedSorts.contains(sortProperty)) {
        throw new IllegalArgumentException("cannot sort by '" + sortProperty + "'");
      }
      sort = descending ? Sort.by(sortProperty).descending() : Sort.by(sortProperty).ascending();
    }
    return new PageQuery(page == null ? 0 : page, size == null ? DEFAULT_SIZE : size, sort);
  }

  /** Like {@link #of}, but a bad value is reported as a 400 {@code INVALID_PAGE_REQUEST}. */
  public static PageQuery parse(
      @Nullable Integer page,
      @Nullable Integer size,
      @Nullable String sortProperty,
      boolean descending,
      Set<String> allowedSorts,
      Sort defaultSort) {
    try {
      return of(page, size, sortProperty, descending, allowedSorts, defaultSort);
    } catch (IllegalArgumentException e) {
      throw new InvalidRequestException("INVALID_PAGE_REQUEST", e.getMessage());
    }
  }

  /** The default sort only: for lists that cannot be re-sorted by the client. */
  public static PageQuery parse(@Nullable Integer page, @Nullable Integer size, Sort defaultSort) {
    return parse(page, size, null, false, Set.of(), defaultSort);
  }

  public Pageable toPageable() {
    return PageRequest.of(page, size, sort);
  }
}
