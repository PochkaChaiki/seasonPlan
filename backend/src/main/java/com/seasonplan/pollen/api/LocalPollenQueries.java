package com.seasonplan.pollen.api;

import com.seasonplan.pollen.domain.ReservationReceipt;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Local journal observations only. This is not a funding or stock query. */
public interface LocalPollenQueries {
  /** Reservation observation for local pollen queries. */
  record ReservationObservation(
      UUID operationId, Instant intentCreatedAt, ReservationReceipt receipt) {}

  /** Point-in-time snapshot of local pollen queries. */
  record Snapshot(
      Instant asOf,
      long materialRevision,
      ReservationObservation reservation,
      BigDecimal recordedConsumptionGrams,
      boolean reservationPending,
      boolean consumptionPending) {}

  /** Returns the local snapshot. */
  Snapshot localSnapshot(UUID planId, long materialRevision);
}
