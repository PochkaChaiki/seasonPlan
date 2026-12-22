package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.season.api.SeasonDraft;
import com.seasonplan.shared.domain.TimeWindow;
import java.util.List;
import java.util.Map;

record SeasonPlanRequest(
    String seasonType,
    List<String> targetTerritories,
    List<TimeWindow> timeWindows,
    Map<String, String> naturalPhenomenonParameters,
    Map<String, Double> targetClimateMetrics,
    com.seasonplan.shared.domain.SeasonSchedule schedule) {
  SeasonDraft toDraft() {
    return new SeasonDraft(
        seasonType,
        targetTerritories,
        timeWindows,
        naturalPhenomenonParameters,
        targetClimateMetrics,
        schedule);
  }
}
