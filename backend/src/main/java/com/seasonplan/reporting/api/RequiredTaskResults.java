package com.seasonplan.reporting.api;

import com.seasonplan.reporting.domain.SeasonReport;
import java.util.List;
import java.util.UUID;

/**
 * Must include every required task, including required catalog categories missing from the plan.
 */
public interface RequiredTaskResults {
  /** Returns the required results. */
  List<SeasonReport.TaskResult> requiredResults(UUID planId);
}
