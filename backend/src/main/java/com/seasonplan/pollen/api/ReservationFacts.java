package com.seasonplan.pollen.api;

import com.seasonplan.pollen.domain.PollenReservationStatus;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * Immutable provider reservation view; no local stock authority or mutable provider object is
 * exposed.
 */
public record ReservationFacts(
    UUID id,
    UUID seasonPlanId,
    BigDecimal requestedAmount,
    BigDecimal confirmedAmount,
    PollenReservationStatus status,
    String comment,
    String confirmedBy,
    Long materialRevision,
    boolean unresolvedOperation) {
  /** Preserves whole-gram callers while storing decimal evidence. */
  public ReservationFacts(
      UUID id,
      UUID seasonPlanId,
      int requestedAmount,
      Integer confirmedAmount,
      PollenReservationStatus status,
      String comment,
      String confirmedBy,
      Long materialRevision,
      boolean unresolvedOperation) {
    this(
        id,
        seasonPlanId,
        BigDecimal.valueOf(requestedAmount),
        confirmedAmount == null ? null : BigDecimal.valueOf(confirmedAmount),
        status,
        comment,
        confirmedBy,
        materialRevision,
        unresolvedOperation);
  }
}
