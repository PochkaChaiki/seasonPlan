package com.seasonplan.pollen.domain;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** Immutable provider agreement evidence, not an independently authoritative stock balance. */
public record ReservationReceipt(
    UUID id,
    UUID seasonPlanId,
    BigDecimal requestedAmount,
    BigDecimal confirmedAmount,
    PollenReservationStatus status,
    String comment,
    String confirmedBy) {
  /** Preserves whole-gram callers while storing decimal evidence. */
  public ReservationReceipt(
      UUID id,
      UUID seasonPlanId,
      int requestedAmount,
      Integer confirmedAmount,
      PollenReservationStatus status,
      String comment,
      String confirmedBy) {
    this(
        id,
        seasonPlanId,
        BigDecimal.valueOf(requestedAmount),
        confirmedAmount == null ? null : BigDecimal.valueOf(confirmedAmount),
        status,
        comment,
        confirmedBy);
  }

  /** Initializes the reservation receipt and validates its inputs. */
  public ReservationReceipt {
    requestedAmount = PollenConsumptionPolicy.reservationGrams(requestedAmount, "requestedAmount");
    if (confirmedAmount != null) {
      confirmedAmount =
          PollenConsumptionPolicy.reservationGrams(confirmedAmount, "confirmedAmount");
    }
    Objects.requireNonNull(status);
    PollenReservation value = new PollenReservation(id, seasonPlanId, requestedAmount);
    switch (status) {
      case CONFIRMED ->
          value.confirm(Objects.requireNonNull(confirmedAmount), comment, confirmedBy);
      case REJECTED -> value.reject(comment, confirmedBy);
      case PENDING -> {
        if (confirmedAmount != null || comment != null || confirmedBy != null) {
          throw new IllegalArgumentException("invalid pending receipt");
        }
      }
      default -> {}
    }
  }

  /** Copies the of. */
  public static ReservationReceipt copyOf(PollenReservation value) {
    return new ReservationReceipt(
        value.id(),
        value.seasonPlanId(),
        value.requestedAmount(),
        value.confirmedAmount(),
        value.status(),
        value.comment(),
        value.confirmedBy());
  }

  /** Returns the snapshot for reservation receipt. */
  public PollenReservation snapshot() {
    var value = new PollenReservation(id, seasonPlanId, requestedAmount);
    if (status == PollenReservationStatus.CONFIRMED) {
      value.confirm(confirmedAmount, comment, confirmedBy);
    } else if (status == PollenReservationStatus.REJECTED) {
      value.reject(comment, confirmedBy);
    }
    return value;
  }
}
