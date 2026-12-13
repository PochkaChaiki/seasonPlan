package com.seasonplan.work.domain;

import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.*;
import java.util.*;

/**
 * Pure replay and event consistency rules. Completion does not invent a required narrative or start
 * fact.
 */
public final class WorkExecutionRules {
  private WorkExecutionRules() {}

  public static void requireReplay(ExecutionFacts fact, ExecutionRequest request, String actorId) {
    if (!fact.request().equals(request) || !fact.actorId().equals(actorId))
      reject("operationId", "execution replay differs from original");
  }

  public static void requireEvent(ExecutionRequest request, List<ExecutionFacts> history) {
    if (request.kind() == ExecutionKind.START
        && history.stream().anyMatch(f -> f.request().kind() == ExecutionKind.START))
      reject("kind", "task already has a start fact");
    if (request.kind() == ExecutionKind.RESULT
        && (request.result() == null || request.result().isBlank()))
      reject("result", "result event requires actual result details");
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
