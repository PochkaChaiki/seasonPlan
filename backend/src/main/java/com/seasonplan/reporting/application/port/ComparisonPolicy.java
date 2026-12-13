package com.seasonplan.reporting.application.port;

import com.seasonplan.reporting.domain.SeasonReport;

/** Approved owner policy. Version identifies the configured rule, not an inferred formula. */
public interface ComparisonPolicy {
  String version();

  java.util.List<SeasonReport> select(
      SeasonReport current, java.util.List<SeasonReport> candidates);
}
