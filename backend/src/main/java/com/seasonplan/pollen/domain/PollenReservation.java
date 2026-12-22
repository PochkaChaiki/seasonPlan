package com.seasonplan.pollen.domain;

import java.math.BigDecimal;
import java.util.UUID;

/** Allocation of pollen for one season plan and the keeper's decision. */
public class PollenReservation {
  private UUID id;
  private UUID seasonPlanId;
  private BigDecimal requestedAmount;
  private BigDecimal confirmedAmount;
  private PollenReservationStatus status;
  private String comment;
  private String confirmedBy;

  /** Initializes the pollen reservation. */
  public PollenReservation() {}

  /** Initializes the pollen reservation and validates its inputs. */
  public PollenReservation(UUID id, UUID seasonPlanId, Number requestedAmount) {
    this.id = java.util.Objects.requireNonNull(id);
    this.seasonPlanId = java.util.Objects.requireNonNull(seasonPlanId);
    this.requestedAmount =
        PollenConsumptionPolicy.reservationGrams(requestedAmount, "requestedAmount");
    this.status = PollenReservationStatus.PENDING;
  }

  /** Returns the unique identifier of the pollen reservation. */
  public UUID id() {
    return id;
  }

  /** Returns the season plan ID. */
  public UUID seasonPlanId() {
    return seasonPlanId;
  }

  /** Returns the requested amount. */
  public BigDecimal requestedAmount() {
    return requestedAmount;
  }

  /** Returns the confirmed amount. */
  public BigDecimal confirmedAmount() {
    return confirmedAmount;
  }

  /** Returns the status. */
  public PollenReservationStatus status() {
    return status;
  }

  /** Returns the comment. */
  public String comment() {
    return comment;
  }

  /** Returns the actor who made the reservation decision, if recorded. */
  public String confirmedBy() {
    return confirmedBy;
  }

  /** True only for a pending decision; exact terminal replay is accepted without mutation. */
  public boolean requiresDecision(
      PollenReservationStatus target, Number amount, String reason, String actor) {
    if (id == null || seasonPlanId == null || status == null) {
      rejectField("reservation", "reservation identity is required");
    }
    BigDecimal normalized = null;
    if (target == PollenReservationStatus.CONFIRMED) {
      if (amount == null) {
        rejectField("confirmedAmount", "amount must be positive");
      }
      normalized = PollenConsumptionPolicy.reservationGrams(amount, "confirmedAmount");
    } else if (target == PollenReservationStatus.REJECTED) {
      if (reason == null || reason.isBlank()) {
        rejectField("comment", "rejection reason is required");
      }
    } else {
      rejectField("status", "only confirmation or rejection is a decision");
    }
    if (actor == null || actor.isBlank()) {
      rejectField("confirmedBy", "decision maker is required");
    }
    if (status == PollenReservationStatus.PENDING) {
      return true;
    }
    if (status == target
        && (target == PollenReservationStatus.CONFIRMED || amount == null)
        && java.util.Objects.equals(confirmedAmount, normalized)
        && java.util.Objects.equals(comment, reason)
        && java.util.Objects.equals(confirmedBy, actor)) {
      return false;
    }
    rejectField("status", "a completed Pollen Tree decision must not change");
    return false;
  }

  /** Confirms the pollen reservation. */
  public void confirm(Number confirmedAmount, String comment, String confirmedBy) {
    if (!requiresDecision(
        PollenReservationStatus.CONFIRMED, confirmedAmount, comment, confirmedBy)) {
      return;
    }
    this.confirmedAmount =
        PollenConsumptionPolicy.reservationGrams(confirmedAmount, "confirmedAmount");
    this.comment = comment;
    this.confirmedBy = confirmedBy;
    this.status = PollenReservationStatus.CONFIRMED;
  }

  /** Rejects the pollen reservation. */
  public void reject(String comment, String confirmedBy) {
    if (!requiresDecision(PollenReservationStatus.REJECTED, null, comment, confirmedBy)) {
      return;
    }
    this.confirmedAmount = null;
    this.comment = comment;
    this.confirmedBy = confirmedBy;
    this.status = PollenReservationStatus.REJECTED;
  }

  private static void rejectField(String field, String message) {
    throw new com.seasonplan.shared.domain.DomainValidationException(
        java.util.Map.of(field, java.util.List.of(message)));
  }
}
