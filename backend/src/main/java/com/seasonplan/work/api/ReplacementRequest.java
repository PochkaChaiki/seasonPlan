package com.seasonplan.work.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Inputs for replacement. */
public record ReplacementRequest(
    UUID operationId, UUID taskId, UUID assignmentId, String participantId) {
  /** Initializes the replacement request and validates its inputs. */
  public ReplacementRequest {
    if (operationId == null
        || taskId == null
        || assignmentId == null
        || participantId == null
        || participantId.isBlank()) {
      throw new com.seasonplan.shared.domain.DomainValidationException(
          Map.of("command", List.of("operation identity and command fields are required")));
    }
  }
}
