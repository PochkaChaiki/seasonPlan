package com.seasonplan.season.domain;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reference.api.ReferenceData.Receipt;
import com.seasonplan.season.api.PlanningPolicyUnavailableException;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;

public final class ApprovalEvidenceRules {
  private ApprovalEvidenceRules() {}

  public static void requireRevision(SeasonPlan plan, long revision) {
    if (revision != plan.materialRevision())
      reject("materialRevision", "current approval revision required");
  }

  public static void requirePreparationState(SeasonPlan plan) {
    if (plan.status() != SeasonPlanStatus.APPROVED
        && plan.status() != SeasonPlanStatus.RITUAL_READY)
      reject("status", "current approved preparation or ready state required");
  }

  public static void requireRole(CurrentActor actor, ActorRole role) {
    if (!actor.roles().contains(role))
      throw new AccessDeniedForRoleException("approval evidence authority required");
  }

  public static ApprovalCondition requireCondition(
      SeasonPlan plan, String key, CurrentActor actor, String reference) {
    var condition =
        plan.approvalConditions().stream()
            .filter(value -> value.key().equals(key))
            .findFirst()
            .orElseThrow(
                () ->
                    new DomainValidationException(
                        Map.of("condition", List.of("condition is not in the current approval"))));
    requireRole(actor, condition.ownerRole());
    if (reference == null || reference.isBlank() || reference.length() > 512)
      reject("evidenceReference", "a bounded, nonblank evidence reference is required");
    return condition;
  }

  public static String requireVersion(String value, String policy) {
    if (value == null || value.isBlank()) throw new PlanningPolicyUnavailableException(policy);
    return value;
  }

  public static void requireNewerReceipt(Receipt current, Receipt replacement) {
    if (!replacement.evidence().issuedAt().isAfter(current.evidence().issuedAt())
        || !replacement.evidence().validUntil().isAfter(current.evidence().validUntil()))
      reject("calendarReceipt", "renewal requires newer provider evidence extending validity");
  }

  public static void requireSameDecision(boolean same) {
    if (!same)
      reject("approvalEvidence", "the approval or evidence does not match the current decision");
  }

  public static void requireOperationId(java.util.UUID id) {
    if (id == null) reject("operationId", "operation identifier is required");
  }

  private static void reject(String field, String reason) {
    throw new DomainValidationException(Map.of(field, List.of(reason)));
  }
}
