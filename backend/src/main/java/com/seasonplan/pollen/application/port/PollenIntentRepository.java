package com.seasonplan.pollen.application.port;

import com.seasonplan.pollen.domain.ConsumptionIntent;
import com.seasonplan.pollen.domain.PollenIntent;
import com.seasonplan.pollen.domain.ReservationBinding;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for pollen intent records. */
public interface PollenIntentRepository {
  /** Consumption claim for pollen intent repository. */
  record ConsumptionClaim(boolean inserted, ConsumptionIntent value) {}

  /** Inserts the consumption. */
  ConsumptionClaim insertConsumption(ConsumptionIntent intent);

  /** Finds the consumption. */
  Optional<ConsumptionIntent> findConsumption(UUID id);

  /** Updates the consumption. */
  void updateConsumption(ConsumptionIntent intent);

  /** Returns the unresolved consumption. */
  Optional<UUID> unresolvedConsumption(UUID planId);

  /** Claim for pollen intent repository. */
  record Claim(boolean inserted, PollenIntent value) {}

  /** Inserts the intent. */
  Claim insert(PollenIntent intent);

  /** Finds the pollen intent by ID. */
  Optional<PollenIntent> find(UUID id);

  /** Updates the intent. */
  void update(PollenIntent intent);

  /** Returns the binding. */
  Optional<ReservationBinding> binding(UUID reservationId);

  /** Binds the pollen intent. */
  void bind(ReservationBinding binding);

  /** Returns the unresolved operation. */
  Optional<UUID> unresolvedOperation(UUID planId);

  /** Reports whether the pollen intent is superseded. */
  boolean superseded(UUID reservationId);

  /** Returns empty when concurrent-looking evidence does not prove a single latest binding. */
  Optional<ReservationBinding> latestBinding(UUID planId, long materialRevision);

  /** A veto of automatic return only; never a source of funding authority. */
  boolean hasOtherPossibleFunding(UUID planId, long materialRevision, UUID rejectedReservationId);

  /** Reports whether the pollen intent has an unresolved. */
  default boolean hasUnresolved(UUID planId) {
    return unresolvedOperation(planId).isPresent();
  }
}
