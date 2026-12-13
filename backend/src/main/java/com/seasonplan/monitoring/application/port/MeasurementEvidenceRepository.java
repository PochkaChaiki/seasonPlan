package com.seasonplan.monitoring.application.port;

import com.seasonplan.monitoring.api.MetricIngestion.Evidence;
import java.util.*;

public interface MeasurementEvidenceRepository {
  Optional<Evidence> find(UUID metricId);

  void insert(Evidence evidence);
}
