package com.seasonplan.pollen.api;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.pollen.domain.PollenCapacity;
import com.seasonplan.pollen.domain.PollenUsage;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** Resource commands and provider-independent resource views; not a local stock authority. */
public interface PollenOperations {
  /**
   * Legacy implementations accept only exact whole grams; decimal implementations override this.
   */
  default ReservationFacts requestReservation(
      UUID planId, UUID requestId, BigDecimal amount, ActorRole role, String actorId) {
    return requestReservation(planId, requestId, amount.intValueExact(), role, actorId);
  }

  /** A missing client key retains the historical deterministic request identity. */
  default ReservationFacts requestReservation(
      UUID planId, BigDecimal amount, ActorRole role, String actorId) {
    return requestReservation(planId, null, amount, role, actorId);
  }

  /** Requests the reservation. */
  ReservationFacts requestReservation(UUID planId, int amount, ActorRole role, String actorId);

  /** Requests the reservation. */
  ReservationFacts requestReservation(
      UUID planId, UUID requestId, int amount, ActorRole role, String actorId);

  /** Legacy implementations fail closed rather than round fractional confirmation evidence. */
  default ReservationFacts confirmReservation(
      UUID id, BigDecimal amount, String comment, ActorRole role, String actorId) {
    return confirmReservation(id, amount.intValueExact(), comment, role, actorId);
  }

  /** Confirms the reservation. */
  ReservationFacts confirmReservation(
      UUID id, int amount, String comment, ActorRole role, String actorId);

  /** Rejects the reservation. */
  ReservationFacts rejectReservation(UUID id, String comment, ActorRole role, String actorId);

  /** Reconcile the original durable intent using safe reads/local application only. */
  ReservationFacts reconcileOperation(UUID operationId, ActorRole role, String actorId);

  /** Returns the reservation facts by ID. */
  ReservationFacts get(UUID id);

  /** Finds the latest reservation facts by season plan ID. */
  Optional<ReservationFacts> findLatestBySeasonPlanId(UUID id);

  /** Finds the authoritative confirmed reservation facts by season plan ID. */
  Optional<ReservationFacts> findAuthoritativeConfirmedBySeasonPlanId(UUID id);

  /** True for plan-wide clearance, false for open agreements, empty for unavailable proof. */
  default Optional<Boolean> draftDeletionClearance(UUID planId) {
    return Optional.empty();
  }

  /** Returns the usage. */
  Optional<PollenUsage> usage(UUID id);

  /** Returns the capacity for pollen. */
  PollenCapacity capacity();

  /** Records the consumption. */
  PollenUsage recordConsumption(
      UUID planId, UUID eventId, BigDecimal grams, ActorRole role, String actorId);

  /** Reconciles the consumption. */
  PollenUsage reconcileConsumption(UUID operationId, ActorRole role, String actorId);
}
