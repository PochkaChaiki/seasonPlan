package com.seasonplan.monitoring.application.port;

import com.seasonplan.monitoring.api.MetricIngestion.Observation;
import java.util.*;

public interface MetricSourceClient {
  record Page(
      String contractVersion,
      String source,
      String sourceVersion,
      UUID seasonPlanId,
      String nextCursor,
      List<Observation> observations) {
    public Page {
      observations = List.copyOf(observations);
      if (!"metrics-v1-proposed".equals(contractVersion)
          || source == null
          || source.isBlank()
          || sourceVersion == null
          || sourceVersion.isBlank()
          || seasonPlanId == null
          || nextCursor == null
          || nextCursor.length() > 512
          || observations.size() > 500) throw new IllegalArgumentException("invalid source page");
    }
  }

  Page fetch(UUID plan, String source, String cursor, int limit);
}
