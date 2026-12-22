package com.seasonplan.work.domain;

import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.ExecutionFacts;
import com.seasonplan.work.api.ExecutionKind;
import com.seasonplan.work.api.ExecutionRequest;
import java.util.List;
import java.util.Map;

/**
 * Pure replay and event consistency rules. Completion does not invent a required narrative or start
 * fact.
 */
public final class WorkExecutionRules {
  private WorkExecutionRules() {}

  /** Checks the replay before allowing the operation. */
  public static void requireReplay(ExecutionFacts fact, ExecutionRequest request, String actorId) {
    if (!fact.request().equals(request) || !fact.actorId().equals(actorId)) {
      reject("operationId", "execution replay differs from original");
    }
  }

  /** Checks the event before allowing the operation. */
  public static void requireEvent(ExecutionRequest request, List<ExecutionFacts> history) {
    if (request.kind() == ExecutionKind.START
        && history.stream().anyMatch(f -> f.request().kind() == ExecutionKind.START)) {
      reject("kind", "task already has a start fact");
    }
    if (request.kind() == ExecutionKind.RESULT
        && (request.result() == null || request.result().isBlank())) {
      reject("result", "result event requires actual result details");
    }
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
