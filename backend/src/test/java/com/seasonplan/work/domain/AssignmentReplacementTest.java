package com.seasonplan.work.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AssignmentReplacementTest {
  @Test
  void preparationCannotCreateAnAlreadySupersededAssignment() {
    var task =
        new MagicTask("task", "description", "water", null, MagicTaskStatus.READY, "WEATHER");
    assertThatThrownBy(
            () ->
                TaskPreparationPolicy.assignment(
                    UUID.randomUUID(),
                    task,
                    "fairy",
                    "LEAD",
                    "water",
                    AssignmentStatus.SUPERSEDED,
                    false,
                    Instant.now()))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
  }

  @Test
  void supersedingPreservesOriginalConfirmationAndCannotBeRepeated() {
    var time = Instant.parse("2026-01-01T00:00:00Z");
    var assignment =
        new FairyAssignment(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "old",
            "LEAD",
            "water",
            AssignmentStatus.CONFIRMED,
            time);
    assignment.supersede();
    assertThat(assignment.status().name()).isEqualTo("SUPERSEDED");
    assertThat(assignment.confirmedAt()).isEqualTo(time);
    assertThatThrownBy(assignment::supersede).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> assignment.confirm(time)).isInstanceOf(IllegalStateException.class);
  }
}
