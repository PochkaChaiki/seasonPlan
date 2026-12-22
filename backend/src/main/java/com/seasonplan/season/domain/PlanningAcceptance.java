package com.seasonplan.season.domain;

import java.time.Instant;
import java.util.UUID;

/** Immutable data describing planning acceptance. */
public record PlanningAcceptance(
    UUID planId,
    long materialRevision,
    UUID editVersion,
    Stage stage,
    UUID calendarReceiptId,
    String conflictPolicyVersion,
    String scheduleProvenance,
    String actorId,
    Instant acceptedAt) {
  /** Supported values for stage. */
  public enum Stage {
    SAVED,
    SUBMITTED,
    VERIFIED,
    APPROVED
  }
}
