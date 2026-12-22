package com.seasonplan.season.api;

import java.time.Instant;
import java.util.UUID;

/** Called by the pollen journal only while applying a validated rejection receipt. */
@FunctionalInterface
public interface ReservationRejection {
  /** Evidence used to verify reservation rejection. */
  record Evidence(
      UUID planId,
      long materialRevision,
      UUID reservationId,
      UUID operationId,
      Instant requestedAt,
      Instant rejectedOperationAt,
      String actorId,
      String reason) {}

  /** Returns the reservation rejection for rejection. */
  void returnForRejection(Evidence evidence);
}
