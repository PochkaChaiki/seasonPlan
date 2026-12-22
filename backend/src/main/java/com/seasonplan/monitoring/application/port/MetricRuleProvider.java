package com.seasonplan.monitoring.application.port;

import com.seasonplan.monitoring.domain.ClimateMetric;
import com.seasonplan.reference.api.MetricDefinition;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

/** Supplies metric rule to callers. */
public interface MetricRuleProvider {
  /** Metric rule for metric rule provider. */
  public record MetricRule(
      BigDecimal target,
      BigDecimal tolerance,
      String version,
      String owner,
      Duration responseTime) {
    /** Initializes the metric rule and validates its inputs. */
    public MetricRule {
      ClimateMetric.score(target, target, tolerance);
      if (version == null
          || version.isBlank()
          || owner == null
          || owner.isBlank()
          || responseTime == null
          || responseTime.isNegative()
          || responseTime.isZero()) {
        throw new IllegalArgumentException("a versioned metric response rule is required");
      }
    }
  }

  /** Resolves the metric rule for the supplied metric. */
  MetricRule forMetric(UUID planId, MetricDefinition metric);
}
