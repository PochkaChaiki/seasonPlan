package com.seasonplan.monitoring.application.port;

import com.seasonplan.monitoring.api.MetricIngestion.Evidence;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for measurement evidence records. */
public interface MeasurementEvidenceRepository {
  /** Finds the evidence by metric ID. */
  Optional<Evidence> find(UUID metricId);

  /** Inserts the evidence. */
  void insert(Evidence evidence);
}
