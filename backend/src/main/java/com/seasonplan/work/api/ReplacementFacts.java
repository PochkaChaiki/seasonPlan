package com.seasonplan.work.api;

import java.time.Instant;
import java.util.UUID;

public record ReplacementFacts(
    ReplacementRequest request,
    UUID newAssignmentId,
    String actorId,
    Instant replacedAt,
    String policyVersion) {}
