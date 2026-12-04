package com.prashant.field_service_platform.shared.paging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

class PageQueryTest {

  private static final Set<String> ALLOWED = Set.of("createdAt", "status");
  private static final Sort DEFAULT_SORT = Sort.by("createdAt").descending();

  @Test
  void missingValuesFallBackToDefaults() {
    PageQuery query = PageQuery.of(null, null, null, false, ALLOWED, DEFAULT_SORT);

    assertThat(query.page()).isZero();
    assertThat(query.size()).isEqualTo(PageQuery.DEFAULT_SIZE);
    assertThat(query.sort()).isEqualTo(DEFAULT_SORT);
  }

  @Test
  void allowedSortIsApplied() {
    PageQuery query = PageQuery.of(2, 50, "status", true, ALLOWED, DEFAULT_SORT);

    assertThat(query.toPageable()).isEqualTo(PageRequest.of(2, 50, Sort.by("status").descending()));
  }

  @Test
  void sortOutsideTheAllowListIsRejected() {
    assertThatThrownBy(() -> PageQuery.of(0, 20, "passwordHash", false, ALLOWED, DEFAULT_SORT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("passwordHash");
  }

  @Test
  void sizeAboveTheMaximumIsRejected() {
    assertThatThrownBy(
            () -> PageQuery.of(0, PageQuery.MAX_SIZE + 1, null, false, ALLOWED, DEFAULT_SORT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void zeroSizeAndNegativePageAreRejected() {
    assertThatThrownBy(() -> PageQuery.of(0, 0, null, false, ALLOWED, DEFAULT_SORT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> PageQuery.of(-1, 10, null, false, ALLOWED, DEFAULT_SORT))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void pageResponseMapsElementsAndCarriesTotals() {
    Page<Integer> page = new PageImpl<>(List.of(1, 2), PageRequest.of(1, 2), 5);

    PageResponse<String> response = PageResponse.from(page, n -> "n" + n);

    assertThat(response.items()).containsExactly("n1", "n2");
    assertThat(response.page()).isEqualTo(1);
    assertThat(response.size()).isEqualTo(2);
    assertThat(response.totalItems()).isEqualTo(5);
    assertThat(response.totalPages()).isEqualTo(3);
  }
}
