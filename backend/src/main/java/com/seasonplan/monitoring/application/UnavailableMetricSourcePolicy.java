package com.seasonplan.monitoring.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.monitoring.application.port.MetricSourcePolicy;
import java.util.UUID;

public final class UnavailableMetricSourcePolicy implements MetricSourcePolicy {
  public String version() {
    throw new IllegalStateException("metric-source-authority policy unavailable");
  }

  public CurrentActor authorize(UUID plan, String source) {
    throw new IllegalStateException("metric-source-authority policy unavailable");
  }
}
