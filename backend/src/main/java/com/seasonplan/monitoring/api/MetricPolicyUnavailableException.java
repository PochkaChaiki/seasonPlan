package com.seasonplan.monitoring.api;

/** Signals a failure concerning metric policy unavailable. */
public final class MetricPolicyUnavailableException extends RuntimeException {
  /** Creates a metric policy unavailable exception. */
  public MetricPolicyUnavailableException() {
    super("metric-assessment-v1 unavailable");
  }
}
