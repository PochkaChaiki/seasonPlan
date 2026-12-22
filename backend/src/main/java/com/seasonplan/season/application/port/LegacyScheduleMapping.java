package com.seasonplan.season.application.port;

import com.seasonplan.season.domain.MaterialParameters;
import com.seasonplan.shared.domain.SeasonSchedule;

/** Capability boundary for legacy schedule mapping. */
public interface LegacyScheduleMapping {
  /** Returns the version identifier for legacy schedule mapping. */
  String version();

  /** Maps the legacy schedule mapping. */
  SeasonSchedule map(MaterialParameters material);
}
