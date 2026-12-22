package com.seasonplan.work.api;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Inputs for execution. */
public record ExecutionRequest(UUID operationId, UUID taskId, ExecutionKind kind, String result) {
  /** Initializes the execution request and validates its inputs. */
  public ExecutionRequest {
    if (operationId == null || taskId == null || kind == null) {
      throw new com.seasonplan.shared.domain.DomainValidationException(
          Map.of("command", List.of("operation identity and command fields are required")));
    }
  }
}
