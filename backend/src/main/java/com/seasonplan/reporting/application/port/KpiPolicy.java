package com.seasonplan.reporting.application.port;

import com.seasonplan.reporting.domain.SeasonReport;

/** Approved owner policy. Version identifies the configured rule, not an inferred formula. */
public interface KpiPolicy {
  /** Returns the version identifier for KPI. */
  String version();

  /** Calculates the KPI. */
  SeasonReport.Kpis calculate(SeasonReport.Snapshot snapshot);
}
