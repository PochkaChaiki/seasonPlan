package com.seasonplan.monitoring.api;

public final class MetricPolicyUnavailableException extends RuntimeException {
  public MetricPolicyUnavailableException() {
    super("metric-assessment-v1 unavailable");
  }
}
