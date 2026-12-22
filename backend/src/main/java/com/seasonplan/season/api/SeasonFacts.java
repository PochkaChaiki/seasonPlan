package com.seasonplan.season.api;

import com.seasonplan.reference.domain.ExecutionRuleSnapshot;
import com.seasonplan.season.domain.ApprovalCondition;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.SeasonSchedule;
import com.seasonplan.shared.domain.TimeWindow;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Immutable persisted season snapshot. Status, conditions, windows and pinned rules are immutable
 * values.
 */
public record SeasonFacts(
    UUID id,
    String seasonType,
    List<String> targetTerritories,
    List<TimeWindow> timeWindows,
    Map<String, String> naturalPhenomenonParameters,
    Map<String, Double> targetClimateMetrics,
    SeasonPlanStatus status,
    String approvalComment,
    List<ChecklistFact> readinessChecklist,
    String createdBy,
    String updatedBy,
    Instant createdAt,
    Instant updatedAt,
    List<ApprovalCondition> approvalConditions,
    ExecutionRuleSnapshot executionRules,
    long materialRevision,
    UUID editVersion,
    SeasonSchedule schedule) {
  /** Checklist fact for season facts. */
  public record ChecklistFact(String key, boolean complete) {}

  /** Initializes the season facts and validates its inputs. */
  public SeasonFacts {
    // Preserve invalid draft values for domain validation, including null map values and list
    // elements.
    targetTerritories = Collections.unmodifiableList(new ArrayList<>(targetTerritories));
    timeWindows = Collections.unmodifiableList(new ArrayList<>(timeWindows));
    naturalPhenomenonParameters =
        Collections.unmodifiableMap(new LinkedHashMap<>(naturalPhenomenonParameters));
    targetClimateMetrics = Collections.unmodifiableMap(new LinkedHashMap<>(targetClimateMetrics));
    readinessChecklist = List.copyOf(readinessChecklist);
    approvalConditions = List.copyOf(approvalConditions);
  }
}
