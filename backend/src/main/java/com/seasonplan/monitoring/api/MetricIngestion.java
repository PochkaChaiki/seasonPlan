package com.seasonplan.monitoring.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.monitoring.domain.ClimateMetric;
import com.seasonplan.shared.domain.ExecutionTime;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Capability boundary for metric ingestion. */
public interface MetricIngestion {
  /** Observation for metric ingestion. */
  record Observation(
      String territory,
      String source,
      String eventId,
      String sourceVersion,
      String metric,
      String unit,
      BigDecimal value,
      Instant observedAt) {
    public Observation {
      for (String text : List.of(territory, source, eventId, sourceVersion, metric, unit)) {
        if (text.isBlank()) {
          throw new IllegalArgumentException("observation identity required");
        }
      }
      value = Objects.requireNonNull(value).stripTrailingZeros();
      observedAt = ExecutionTime.canonical(Objects.requireNonNull(observedAt));
    }
  }

  /** Batch for metric ingestion. */
  record Batch(List<Observation> observations) {
    public Batch {
      observations = List.copyOf(observations);
      if (observations.isEmpty() || observations.size() > 500) {
        throw new IllegalArgumentException("import size must be 1..500");
      }
    }
  }

  /** Evidence used to verify metric ingestion. */
  record Evidence(
      UUID metricId,
      Observation observation,
      Instant receivedAt,
      String actorId,
      long targetRevision,
      String ruleVersion,
      String policyVersion) {
    public Evidence {
      Objects.requireNonNull(metricId);
      Objects.requireNonNull(observation);
      receivedAt = ExecutionTime.canonical(Objects.requireNonNull(receivedAt));
      for (String text : List.of(actorId, ruleVersion, policyVersion)) {
        if (text.isBlank()) {
          throw new IllegalArgumentException("measurement evidence required");
        }
      }
      if (targetRevision < 0) {
        throw new IllegalArgumentException("invalid target revision");
      }
    }
  }

  /**
   * Null evidence denotes an explicitly unknown historical ingestion provenance, never a backfill.
   */
  record Fact(ClimateMetric metric, Evidence evidence) {}

  /** Records the metric ingestion. */
  Fact record(UUID planId, Observation observation, CurrentActor actor);

  /** Imports the metrics. */
  List<Fact> importMetrics(UUID planId, Batch batch, CurrentActor actor);

  /** Returns the history for metric ingestion. */
  List<Fact> history(UUID planId);
}
