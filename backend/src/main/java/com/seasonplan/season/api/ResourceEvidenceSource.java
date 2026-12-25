package com.seasonplan.season.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Season-owned read port; workflows obtain external resource facts through the resource owner's
 * API.
 */
public interface ResourceEvidenceSource {
  /** Allowed status values for resource evidence source. */
  enum Status {
    PENDING,
    CONFIRMED,
    REJECTED
  }

  /** Reservation for resource evidence source. */
  record Reservation(
      UUID id,
      UUID seasonPlanId,
      Status status,
      String comment,
      Long materialRevision,
      boolean unresolvedOperation) {}

  /** Returns the latest pollen reservation evidence for the plan. */
  Optional<Reservation> latestFor(UUID planId);

  /** True for plan-wide clearance, false for open agreements, empty for unavailable proof. */
  default Optional<Boolean> draftDeletionClearance(UUID planId) {
    return Optional.empty();
  }

  /** Returns confirmed pollen reservation evidence for the plan. */
  Optional<Reservation> confirmedFor(UUID planId);
}
