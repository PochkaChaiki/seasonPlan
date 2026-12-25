package com.seasonplan.season.application.port;

import com.seasonplan.season.domain.SeasonPlan;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for season plan records. */
public interface SeasonPlanRepository {
  /** Serialize window-conflict decisions across plans until the command transaction ends. */
  void lockSeasonWindows();

  /** Saves the plan. */
  SeasonPlan save(SeasonPlan plan);

  /** Finds a season plan by ID. */
  Optional<SeasonPlan> findById(UUID id);

  /** Finds the immutable creator for authorized history, including deleted drafts. */
  default Optional<String> findHistoryCreator(UUID id) {
    return findById(id).map(SeasonPlan::createdBy);
  }

  /** Returns all operational season plans. */
  List<SeasonPlan> findAll();

  /** Returns the material history. */
  List<com.seasonplan.season.domain.MaterialRevision> materialHistory(UUID id);

  /** Records the acceptance. */
  void recordAcceptance(com.seasonplan.season.domain.PlanningAcceptance acceptance);

  /** Returns the approved acceptance. */
  Optional<com.seasonplan.season.domain.PlanningAcceptance> approvedAcceptance(
      UUID id, long materialRevision);

  /** Records the readiness. */
  void recordReadiness(com.seasonplan.season.domain.ReadinessEvidence evidence);
}
