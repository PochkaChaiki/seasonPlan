package com.seasonplan.monitoring.application.port;

import com.seasonplan.monitoring.domain.ClimateMetric;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for climate metric records. */
public interface ClimateMetricRepository {
  /** Returns the by import key. */
  Optional<ClimateMetric> byImportKey(String source, String eventId);

  /** Resolves the climate metric for the supplied plan. */
  List<ClimateMetric> forPlan(UUID planId);

  /** (source, sourceEventId) is globally unique. */
  void save(ClimateMetric metric);
}
