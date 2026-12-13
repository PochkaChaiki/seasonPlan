package com.seasonplan.reference.api;

import java.util.Arrays;
import java.util.List;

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

  public String key() {
    return key;
  }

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

  public static MetricDefinition forKey(String key) {
    return Arrays.stream(values())
        .filter(value -> value.key.equals(key))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("unknown metric: " + key));
  }
}
