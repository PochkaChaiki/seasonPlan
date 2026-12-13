package com.seasonplan.work.domain;

import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.*;
import java.util.*;

public final class AssignmentReplacementRules {
  private AssignmentReplacementRules() {}

  public static void requireCurrent(FairyAssignment assignment) {
    if (assignment.status() == AssignmentStatus.SUPERSEDED)
      reject("assignmentId", "assignment is already superseded");
  }

  public static void requireReplay(
      ReplacementFacts fact, ReplacementRequest request, String actorId) {
    if (!fact.request().equals(request) || !fact.actorId().equals(actorId))
      reject("operationId", "replacement replay differs from original");
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
