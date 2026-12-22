package com.seasonplan.monitoring.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.api.MetricPolicyUnavailableException;
import com.seasonplan.monitoring.application.port.MetricAssessmentPolicy;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;
import java.util.UUID;

/** Fail-closed fallback when metric assessment policy is not configured. */
public final class UnavailableMetricAssessmentPolicy implements MetricAssessmentPolicy {
  /** Rejects operations when metric assessment is unavailable. */
  public void requireAvailable() {
    throw new MetricPolicyUnavailableException();
  }

  /** Evaluates the supplied facts for metric assessment. */
  public Assessment evaluate(
      SeasonFacts plan,
      MetricIngestion.Observation observation,
      UUID metricId,
      Instant receivedAt,
      CurrentActor actor) {
    throw new MetricPolicyUnavailableException();
  }
}
