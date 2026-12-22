package com.seasonplan.season.api;

import com.seasonplan.identity.api.ActorRole;
import java.util.UUID;

/** Called by the operation owner inside the locked command transaction, before a side effect. */
@FunctionalInterface
public interface EmergencyRestrictions {
  /** Supported values for operation. */
  enum Operation {
    RITUAL_PROTOCOL_EVENT,
    POLLEN_REQUEST,
    POLLEN_CONFIRM,
    POLLEN_REJECT,
    POLLEN_AMEND,
    TASK_START,
    TASK_COMPLETE
  }

  /** Attempt for emergency restrictions. */
  record Attempt(Operation operation, UUID subjectId, String detail) {}

  /** Returns the unconfigured. */
  static EmergencyRestrictions unconfigured() {
    return (season, attempt, roles, actor) -> {};
  }

  /** Rejects operations that are not permitted by the emergency restrictions rules. */
  void requireAllowed(
      SeasonFacts season, Attempt attempt, java.util.Set<ActorRole> roles, String actorId);
}
