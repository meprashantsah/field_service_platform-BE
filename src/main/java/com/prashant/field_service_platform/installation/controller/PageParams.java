package com.prashant.field_service_platform.installation.controller;

import com.prashant.field_service_platform.shared.error.InvalidRequestException;
import com.prashant.field_service_platform.shared.paging.PageQuery;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Sort;

/** Turns raw paging parameters into a PageQuery, reporting bad values as a 400. */
final class PageParams {

  private static final Set<String> JOB_SORTS =
      Set.of("createdAt", "scheduledStart", "status", "jobNumber");

  private PageParams() {}

  static PageQuery forJobs(
      @Nullable Integer page, @Nullable Integer size, @Nullable String sort, boolean desc) {
    try {
      return PageQuery.of(
          page, size, sort, desc, JOB_SORTS, Sort.by(Sort.Direction.DESC, "createdAt"));
    } catch (IllegalArgumentException e) {
      throw new InvalidRequestException("INVALID_PAGE_REQUEST", e.getMessage());
    }
  }

  static PageQuery forServices(@Nullable Integer page, @Nullable Integer size) {
    try {
      return PageQuery.of(page, size, null, false, Set.of(), Sort.by("serviceNumber"));
    } catch (IllegalArgumentException e) {
      throw new InvalidRequestException("INVALID_PAGE_REQUEST", e.getMessage());
    }
  }

  /** Oldest first, so the review queue is worked in the order things arrived. */
  static PageQuery forCompletions(@Nullable Integer page, @Nullable Integer size) {
    try {
      return PageQuery.of(page, size, null, false, Set.of(), Sort.by("receivedAt"));
    } catch (IllegalArgumentException e) {
      throw new InvalidRequestException("INVALID_PAGE_REQUEST", e.getMessage());
    }
  }

  static void checkPaging(int page, int size) {
    try {
      new PageQuery(page, size, Sort.unsorted());
    } catch (IllegalArgumentException e) {
      throw new InvalidRequestException("INVALID_PAGE_REQUEST", e.getMessage());
    }
  }
}
