package com.seasonplan.season.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.application.port.ApprovalConditionPolicy;
import com.seasonplan.season.domain.ApprovalCondition;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;

/** Temporary educational evidence policy; approval scope and authority remain service guards. */
public final class EducationalApprovalConditionPolicy implements ApprovalConditionPolicy {
  private static final String PREFIX = "checklist:";

  @Override
  public String version() {
    return "educational-checklist-approval-condition-v1";
  }

  @Override
  public void requireValid(
      SeasonFacts plan, ApprovalCondition condition, String reference, CurrentActor actor) {
    String requirement = condition.evidenceRequirement();
    if (!requirement.startsWith(PREFIX) || requirement.substring(PREFIX.length()).isBlank()) {
      reject("evidenceRequirement", "educational evidence requires checklist:<key>");
    }
    String key = requirement.substring(PREFIX.length());
    String expected = PREFIX + plan.id() + ":" + plan.materialRevision() + ":" + key;
    if (!expected.equals(reference)) {
      reject("evidenceReference", "expected current plan and revision reference: " + expected);
    }
    if (plan.readinessChecklist().stream()
        .noneMatch(fact -> key.equals(fact.key()) && fact.complete())) {
      reject("evidenceReference", "current plan checklist item must be complete: " + key);
    }
  }

  private static void reject(String field, String reason) {
    throw new DomainValidationException(Map.of(field, List.of(reason)));
  }
}
