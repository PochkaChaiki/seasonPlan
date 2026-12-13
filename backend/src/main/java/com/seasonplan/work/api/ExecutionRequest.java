package com.seasonplan.work.api;

import java.util.*;

public record ExecutionRequest(UUID operationId, UUID taskId, ExecutionKind kind, String result) {
  public ExecutionRequest {
    if (operationId == null || taskId == null || kind == null)
      throw new com.seasonplan.shared.domain.DomainValidationException(
          Map.of("command", List.of("operation identity and command fields are required")));
  }
}
