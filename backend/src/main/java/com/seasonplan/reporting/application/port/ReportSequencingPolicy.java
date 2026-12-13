package com.seasonplan.reporting.application.port;

import com.seasonplan.reporting.domain.SeasonReport;

/** Approved owner policy. Version identifies the configured rule, not an inferred formula. */
public interface ReportSequencingPolicy {
  String version();

  void requireApproval(
      com.seasonplan.season.api.SeasonFacts plan,
      SeasonReport report,
      com.seasonplan.identity.api.CurrentActor actor);
}
