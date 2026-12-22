package com.seasonplan.work.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FairyAssignmentConfirmationTest {
  @Test
  void confirmsExistingPendingAssignmentWithActualTime() {
    var assignment =
        new FairyAssignment(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "fairy",
            "keeper",
            "growth",
            AssignmentStatus.PROPOSED);
    var time = Instant.parse("2026-01-01T00:00:00Z");
    assignment.confirm(time);
    assertEquals(AssignmentStatus.CONFIRMED, assignment.status());
    assertEquals(time, assignment.confirmedAt());
  }
}
