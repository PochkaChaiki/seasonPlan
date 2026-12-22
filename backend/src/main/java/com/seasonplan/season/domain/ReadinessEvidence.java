package com.seasonplan.season.domain;

import com.seasonplan.season.api.SeasonFacts.ChecklistFact;
import com.seasonplan.season.api.SeasonReadiness;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Evidence used to verify readiness. */
public record ReadinessEvidence(
    UUID planId,
    long materialRevision,
    UUID editVersion,
    String actorId,
    Instant recordedAt,
    List<ChecklistFact> checklist,
    List<ApprovalCondition> approvalConditions,
    SeasonReadiness.Assessment assessment) {
  /** Initializes the readiness evidence and validates its inputs. */
  public ReadinessEvidence {
    checklist = List.copyOf(checklist);
    approvalConditions = List.copyOf(approvalConditions);
  }
}
