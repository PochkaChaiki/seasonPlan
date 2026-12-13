package com.seasonplan.season.application.port;

import com.seasonplan.season.domain.PlanningAcceptance.Stage;
import com.seasonplan.season.domain.SeasonWindowCandidate;
import java.util.List;
import java.util.Map;

/**
 * Selects the conflict scope, operative windows and interval boundary rule. Called under the window
 * lock.
 */
public interface SeasonWindowConflictPolicy {
  String version();

  Map<String, List<String>> conflicts(
      Stage stage, SeasonWindowCandidate subject, List<SeasonWindowCandidate> otherPlans);
}
