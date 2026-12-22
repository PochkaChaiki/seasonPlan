package com.seasonplan.work.api;

import java.time.Instant;
import java.util.UUID;

/** Read-only facts about replacement. */
public record ReplacementFacts(
    ReplacementRequest request,
    UUID newAssignmentId,
    String actorId,
    Instant replacedAt,
    String policyVersion) {}
