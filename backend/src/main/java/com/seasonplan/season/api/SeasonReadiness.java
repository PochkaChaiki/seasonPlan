package com.seasonplan.season.api;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Current readiness facts supplied to the season owner without coupling it to other implementations. */
@FunctionalInterface
public interface SeasonReadiness {
    record Funding(UUID reservationId, Long materialRevision, Integer confirmedAmount, String status, boolean unresolved) { }
    record Confirmation(UUID assignmentId, String participant, String role, String talent, String status, Instant confirmedAt) { }
    record Task(UUID taskId, String status, String category, String requiredTalent, List<Confirmation> assignments) {
        public Task { assignments = List.copyOf(assignments); }
    }
    record Assessment(List<String> blockers, UUID calendarReceiptId, String executionRulesVersion, String catalogVersion,
                      Funding latestFunding, Funding authoritativeFunding, List<Task> tasks,
                      List<UUID> criticalIncidents, Set<String> requiredEvents,
                      List<SeasonApprovalEvidence.ConditionReceipt> satisfiedConditions) {
        public Assessment(List<String> blockers, UUID calendarReceiptId, String executionRulesVersion, String catalogVersion,
                          Funding latestFunding, Funding authoritativeFunding, List<Task> tasks,
                          List<UUID> criticalIncidents, Set<String> requiredEvents) {
            this(blockers, calendarReceiptId, executionRulesVersion, catalogVersion, latestFunding, authoritativeFunding,
                    tasks, criticalIncidents, requiredEvents, List.of());
        }
        public Assessment {
            satisfiedConditions = List.copyOf(satisfiedConditions);
            blockers = List.copyOf(blockers);
            tasks = List.copyOf(tasks);
            criticalIncidents = List.copyOf(criticalIncidents);
            requiredEvents = Set.copyOf(requiredEvents);
        }
    }
    List<String> blockers(UUID planId);
    default Assessment assess(UUID planId) {
        return new Assessment(blockers(planId), null, null, null, null, null, List.of(), List.of(), Set.of());
    }
}
