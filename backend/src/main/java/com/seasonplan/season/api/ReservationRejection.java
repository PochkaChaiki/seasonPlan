package com.seasonplan.season.api;

import java.time.Instant;
import java.util.UUID;

/** Called by the pollen journal only while applying a validated rejection receipt. */
@FunctionalInterface
public interface ReservationRejection {
  record Evidence(
      UUID planId,
      long materialRevision,
      UUID reservationId,
      UUID operationId,
      Instant requestedAt,
      Instant rejectedOperationAt,
      String actorId,
      String reason) {}

  void returnForRejection(Evidence evidence);
}
