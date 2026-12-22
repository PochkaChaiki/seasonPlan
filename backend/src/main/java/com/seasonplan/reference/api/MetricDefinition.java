package com.seasonplan.reference.api;

import java.util.Arrays;
import java.util.List;

/** Supported climate measurements and their canonical units. */
public enum MetricDefinition {
  TEMPERATURE("temperature", "CELSIUS"),
  HUMIDITY("humidity", "PERCENT"),
  POLLEN_DENSITY("pollen_density", "G_PER_M3"),
  MIGRATION_INDEX("migration_index", "INDEX");

  private static final List<MetricDefinition> REQUIRED_PLAN_METRICS =
      List.of(TEMPERATURE, HUMIDITY, POLLEN_DENSITY);
  private final String key;
  private final String unit;

  MetricDefinition(String key, String unit) {
    this.key = key;
    this.unit = unit;
  }

  /** Returns the key. */
  public String key() {
    return key;
  }

  /** Returns the unit. */
  public String unit() {
    return unit;
  }

  /**
   * Supported observation types can grow without changing mandatory plan targets or legacy rule
   * settings.
   */
  public static List<MetricDefinition> requiredPlanMetrics() {
    return REQUIRED_PLAN_METRICS;
  }

  /** Resolves the metric definition for the supplied key. */
  public static MetricDefinition forKey(String key) {
    return Arrays.stream(values())
        .filter(value -> value.key.equals(key))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("unknown metric: " + key));
  }
}
