package com.seasonplan.ritual.api;

import com.seasonplan.pollen.api.ReservationFacts;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.work.api.AssignmentFacts;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public pure-decision contract implemented by the ritual domain. No repositories or external
 * calls.
 */
public interface ReadinessEvaluation {
  /** Read-only facts about task. */
  record TaskFacts(com.seasonplan.work.api.TaskFacts task, List<AssignmentFacts> assignments) {
    public TaskFacts {
      assignments = List.copyOf(assignments);
    }
  }

  /** Rejects a missing or invalid catalog. */
  void requireCatalog(SeasonFacts plan);

  /** Reports whether resource authority is required. */
  boolean requiresResourceAuthority(UUID planId, Optional<ReservationFacts> latest);

  /** Evaluates the supplied facts for readiness evaluation. */
  default RitualReadinessChecker.Readiness evaluate(
      SeasonFacts plan,
      Optional<ReservationFacts> latest,
      Optional<ReservationFacts> authoritative,
      List<TaskFacts> tasks,
      List<MagicIncident> incidents) {
    return evaluate(plan, latest, authoritative, tasks, incidents, java.util.Set.of());
  }

  /** Evaluates the supplied facts for readiness evaluation. */
  RitualReadinessChecker.Readiness evaluate(
      SeasonFacts plan,
      Optional<ReservationFacts> latest,
      Optional<ReservationFacts> authoritative,
      List<TaskFacts> tasks,
      List<MagicIncident> incidents,
      java.util.Set<String> satisfiedConditions);

  /** Rejects readiness evaluation when the plan lacks required historical facts. */
  void legacyRecordsUnavailable();
}
