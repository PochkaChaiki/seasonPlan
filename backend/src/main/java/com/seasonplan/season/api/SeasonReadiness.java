package com.seasonplan.season.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Current readiness facts supplied to the season owner without coupling it to other
 * implementations.
 */
@FunctionalInterface
public interface SeasonReadiness {
  /** Funding for season readiness. */
  record Funding(
      UUID reservationId,
      Long materialRevision,
      BigDecimal confirmedAmount,
      String status,
      boolean unresolved) {
    /** Preserves whole-gram callers while storing decimal evidence. */
    public Funding(
        UUID reservationId,
        Long materialRevision,
        int confirmedAmount,
        String status,
        boolean unresolved) {
      this(
          reservationId, materialRevision, BigDecimal.valueOf(confirmedAmount), status, unresolved);
    }
  }

  /** Confirmation for season readiness. */
  record Confirmation(
      UUID assignmentId,
      String participant,
      String role,
      String talent,
      String status,
      Instant confirmedAt) {}

  /** Task for season readiness. */
  record Task(
      UUID taskId,
      String status,
      String category,
      String requiredTalent,
      List<Confirmation> assignments) {
    public Task {
      assignments = List.copyOf(assignments);
    }
  }

  /** Assessment for season readiness. */
  record Assessment(
      List<String> blockers,
      UUID calendarReceiptId,
      String executionRulesVersion,
      String catalogVersion,
      Funding latestFunding,
      Funding authoritativeFunding,
      List<Task> tasks,
      List<UUID> criticalIncidents,
      Set<String> requiredEvents,
      List<SeasonApprovalEvidence.ConditionReceipt> satisfiedConditions) {
    public Assessment(
        List<String> blockers,
        UUID calendarReceiptId,
        String executionRulesVersion,
        String catalogVersion,
        Funding latestFunding,
        Funding authoritativeFunding,
        List<Task> tasks,
        List<UUID> criticalIncidents,
        Set<String> requiredEvents) {
      this(
          blockers,
          calendarReceiptId,
          executionRulesVersion,
          catalogVersion,
          latestFunding,
          authoritativeFunding,
          tasks,
          criticalIncidents,
          requiredEvents,
          List.of());
    }

    public Assessment {
      satisfiedConditions = List.copyOf(satisfiedConditions);
      blockers = List.copyOf(blockers);
      tasks = List.copyOf(tasks);
      criticalIncidents = List.copyOf(criticalIncidents);
      requiredEvents = Set.copyOf(requiredEvents);
    }
  }

  /** Returns the blockers. */
  List<String> blockers(UUID planId);

  /** Assesses the season readiness. */
  default Assessment assess(UUID planId) {
    return new Assessment(
        blockers(planId), null, null, null, null, null, List.of(), List.of(), Set.of());
  }
}
