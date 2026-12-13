package com.seasonplan.work.api;

import java.util.*;

public record ReplacementRequest(
    UUID operationId, UUID taskId, UUID assignmentId, String participantId) {
  public ReplacementRequest {
    if (operationId == null
        || taskId == null
        || assignmentId == null
        || participantId == null
        || participantId.isBlank())
      throw new com.seasonplan.shared.domain.DomainValidationException(
          Map.of("command", List.of("operation identity and command fields are required")));
  }
}
