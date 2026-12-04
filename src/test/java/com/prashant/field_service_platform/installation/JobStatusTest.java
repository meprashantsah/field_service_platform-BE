package com.prashant.field_service_platform.installation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.prashant.field_service_platform.installation.domain.JobStatus;
import com.prashant.field_service_platform.shared.error.ConflictException;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Every pair of statuses: the legal moves are exactly the eight listed here. */
class JobStatusTest {

  private static final Set<String> LEGAL =
      Set.of(
          "SCHEDULED>ASSIGNED",
          "SCHEDULED>CANCELLED",
          "ASSIGNED>ASSIGNED",
          "ASSIGNED>IN_PROGRESS",
          "ASSIGNED>COMPLETED",
          "ASSIGNED>CANCELLED",
          "IN_PROGRESS>COMPLETED",
          "IN_PROGRESS>CANCELLED");

  static Stream<Arguments> allPairs() {
    return Stream.of(JobStatus.values())
        .flatMap(from -> Stream.of(JobStatus.values()).map(to -> Arguments.of(from, to)));
  }

  @ParameterizedTest(name = "{0} -> {1}")
  @MethodSource("allPairs")
  void onlyTheListedMovesAreLegal(JobStatus from, JobStatus to) {
    boolean legal = LEGAL.contains(from + ">" + to);

    assertThat(from.canMoveTo(to)).isEqualTo(legal);
    if (legal) {
      assertThatCode(() -> from.requireMoveTo(to)).doesNotThrowAnyException();
    } else {
      assertThatThrownBy(() -> from.requireMoveTo(to))
          .isInstanceOf(ConflictException.class)
          .hasMessageContaining(from.name());
    }
  }

  @ParameterizedTest
  @MethodSource("editableCases")
  void onlyScheduledAndAssignedJobsAreEditable(JobStatus status, boolean editable) {
    assertThat(status.isEditable()).isEqualTo(editable);
  }

  static Stream<Arguments> editableCases() {
    return Stream.of(
        Arguments.of(JobStatus.SCHEDULED, true),
        Arguments.of(JobStatus.ASSIGNED, true),
        Arguments.of(JobStatus.IN_PROGRESS, false),
        Arguments.of(JobStatus.COMPLETED, false),
        Arguments.of(JobStatus.CANCELLED, false));
  }
}
