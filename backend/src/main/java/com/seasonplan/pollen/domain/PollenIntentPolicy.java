package com.seasonplan.pollen.domain;

import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;

/** Funding identity and terminal-season controls, evaluated from owner-supplied facts only. */
public final class PollenIntentPolicy {
  private PollenIntentPolicy() {}

  /** Reports whether the pollen intent is terminal. */
  public static boolean terminal(SeasonPlanStatus status) {
    return status == SeasonPlanStatus.COMPLETED || status == SeasonPlanStatus.ARCHIVED;
  }

  /** Rejects pollen mutations for a terminal season plan. */
  public static void requireMutable(SeasonPlanStatus status) {
    if (terminal(status)) {
      reject("status", "terminal season resource operations are frozen");
    }
  }

  /** Rejects a new mutation while a prior pollen operation remains unresolved. */
  public static void requireSettled(java.util.Optional<java.util.UUID> unresolved) {
    unresolved.ifPresent(
        id -> {
          throw new com.seasonplan.pollen.api.PollenCommandPendingException(id);
        });
  }

  /** Requires an authoritative reservation binding for the current revision. */
  public static void requireBinding(ReservationBinding binding, long revision) {
    requireRevision(binding.materialRevision(), revision);
  }

  /** Rejects a missing or invalid revision. */
  public static void requireRevision(long captured, long current) {
    if (captured != current) {
      obsolete();
    }
  }

  /** Rejects resource evidence captured for an obsolete material revision. */
  public static void obsolete() {
    reject(
        "materialRevision",
        "resource evidence belongs to an obsolete material revision; request current resources");
  }

  private static void reject(String field, String text) {
    throw new DomainValidationException(Map.of(field, List.of(text)));
  }
}
