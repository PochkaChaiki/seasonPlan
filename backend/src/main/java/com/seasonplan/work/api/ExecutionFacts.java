package com.seasonplan.work.api;

import java.time.Instant;
import java.util.List;

/**
 * Confirmed assignment snapshots observed by this command, not inferred historical participation.
 */
public record ExecutionFacts(
    ExecutionRequest request,
    String actorId,
    Instant recordedAt,
    String provenance,
    String policyVersion,
    List<AssignmentFacts> participants) {
  /** Initializes the execution facts and validates its inputs. */
  public ExecutionFacts {
    participants = List.copyOf(participants);
  }
}
