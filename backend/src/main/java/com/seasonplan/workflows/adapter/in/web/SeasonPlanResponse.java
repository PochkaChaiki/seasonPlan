package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.domain.ApprovalCondition;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.TimeWindow;
import java.util.List;
import java.util.Map;
import java.util.UUID;

record SeasonPlanResponse(
    UUID id,
    String seasonType,
    List<String> targetTerritories,
    List<TimeWindow> timeWindows,
    Map<String, String> naturalPhenomenonParameters,
    Map<String, Double> targetClimateMetrics,
    SeasonPlanStatus status,
    String approvalComment,
    List<ApprovalCondition> approvalConditions,
    List<ChecklistItemResponse> readinessChecklist,
    String createdBy,
    String updatedBy) {
  static SeasonPlanResponse from(SeasonFacts plan) {
    return new SeasonPlanResponse(
        plan.id(),
        plan.seasonType(),
        plan.targetTerritories(),
        plan.timeWindows(),
        plan.naturalPhenomenonParameters(),
        plan.targetClimateMetrics(),
        plan.status(),
        plan.approvalComment(),
        plan.approvalConditions(),
        plan.readinessChecklist().stream().map(ChecklistItemResponse::from).toList(),
        plan.createdBy(),
        plan.updatedBy());
  }
}
