package com.seasonplan.season.application;

import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.season.domain.SeasonPlan;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Shared helpers for service. */
public final class ServiceSupport {
  private ServiceSupport() {}

  /** Returns the plan. */
  public static SeasonPlan plan(SeasonPlanRepository plans, UUID id, SeasonPlanStatus... allowed) {
    SeasonPlan plan =
        plans.findById(id).orElseThrow(() -> new NotFoundException("season plan not found: " + id));
    plan.requireOperationalState(allowed);
    return plan;
  }

  /** Rejects the service support. */
  public static void reject(String field, String message) {
    LinkedHashMap<String, List<String>> errors = new LinkedHashMap<>();
    errors.put(field, List.of(message));
    throw new DomainValidationException(errors);
  }

  static SeasonPlan copyDraft(SeasonPlan plan) {
    return SeasonFactMapper.draft(
        new com.seasonplan.season.api.SeasonDraft(
            plan.seasonType(),
            plan.targetTerritories(),
            plan.timeWindows(),
            plan.naturalPhenomenonParameters(),
            plan.targetClimateMetrics(),
            plan.schedule()));
  }

  /** Isolate transitions from mutable legacy repository objects until the command commits. */
  public static SeasonPlan copy(SeasonPlan plan) {
    SeasonPlan copy =
        SeasonPlan.rehydrate(
            plan.id(),
            plan.seasonType(),
            plan.targetTerritories(),
            plan.timeWindows(),
            plan.naturalPhenomenonParameters(),
            plan.targetClimateMetrics(),
            plan.status(),
            plan.approvalComment(),
            plan.readinessChecklist(),
            plan.createdBy(),
            plan.updatedBy(),
            plan.createdAt(),
            plan.updatedAt(),
            plan.approvalConditions(),
            plan.materialRevisionStamp());
    if (plan.executionRules() != null) {
      copy.pinExecutionRules(plan.executionRules());
    }
    copy.setSchedule(plan.schedule());
    if (plan.editVersion() != null) {
      copy.restoreEditVersion(plan.editVersion());
    }
    return copy;
  }
}
