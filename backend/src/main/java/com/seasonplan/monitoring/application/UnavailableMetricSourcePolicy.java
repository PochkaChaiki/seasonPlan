package com.seasonplan.monitoring.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.monitoring.application.port.MetricSourcePolicy;
import java.util.UUID;

/** Fail-closed fallback when metric source policy is not configured. */
public final class UnavailableMetricSourcePolicy implements MetricSourcePolicy {
  /** Returns the version identifier for metric source. */
  public String version() {
    throw new IllegalStateException("metric-source-authority policy unavailable");
  }

  /** Authorizes the metric source. */
  public CurrentActor authorize(UUID plan, String source) {
    throw new IllegalStateException("metric-source-authority policy unavailable");
  }
}
