package com.seasonplan.ritual.api;

import com.seasonplan.ritual.domain.RitualSession;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Checks whether ritual readiness requirements are satisfied. */
public interface RitualReadinessChecker {
  /** Readiness for ritual readiness checker. */
  public record Readiness(
      List<String> blockers,
      List<RitualSession.Participant> participants,
      Set<String> requiredEvents) {
    /** Initializes the readiness and validates its inputs. */
    public Readiness {
      blockers = List.copyOf(blockers);
      participants = List.copyOf(participants);
      requiredEvents = Set.copyOf(requiredEvents);
      if (requiredEvents.isEmpty()) {
        throw new IllegalArgumentException("ritual completion events must be configured");
      }
    }
  }

  /** Inspects the supplied facts for ritual readiness checker. */
  Readiness inspect(UUID planId);
}
