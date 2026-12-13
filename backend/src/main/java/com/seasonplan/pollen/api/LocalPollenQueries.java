package com.seasonplan.pollen.api;

import com.seasonplan.pollen.domain.ReservationReceipt;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Local journal observations only. This is not a funding or stock query. */
public interface LocalPollenQueries {
  record ReservationObservation(
      UUID operationId, Instant intentCreatedAt, ReservationReceipt receipt) {}

  record Snapshot(
      Instant asOf,
      long materialRevision,
      ReservationObservation reservation,
      BigDecimal recordedConsumptionGrams,
      boolean reservationPending,
      boolean consumptionPending) {}

  Snapshot localSnapshot(UUID planId, long materialRevision);
}
