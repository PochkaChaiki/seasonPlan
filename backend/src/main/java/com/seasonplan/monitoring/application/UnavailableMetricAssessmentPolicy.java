package com.seasonplan.monitoring.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.monitoring.api.*;
import com.seasonplan.monitoring.application.port.MetricAssessmentPolicy;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;
import java.util.UUID;

public final class UnavailableMetricAssessmentPolicy implements MetricAssessmentPolicy {
  public void requireAvailable() {
    throw new MetricPolicyUnavailableException();
  }

  public Assessment evaluate(
      SeasonFacts plan,
      MetricIngestion.Observation observation,
      UUID metricId,
      Instant receivedAt,
      CurrentActor actor) {
    throw new MetricPolicyUnavailableException();
  }
}
