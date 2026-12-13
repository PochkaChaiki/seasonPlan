package com.seasonplan.reporting.application.port;

import com.seasonplan.reporting.domain.SeasonReport;

/** Approved owner policy. Version identifies the configured rule, not an inferred formula. */
public interface KpiPolicy {
  String version();

  SeasonReport.Kpis calculate(SeasonReport.Snapshot snapshot);
}
