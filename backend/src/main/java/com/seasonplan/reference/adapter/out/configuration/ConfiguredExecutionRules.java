package com.seasonplan.reference.adapter.out.configuration;

import com.seasonplan.reference.adapter.out.fake.EducationalSeasonalCatalogPolicy;
import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.reference.api.ReferenceUnavailableException;
import com.seasonplan.reference.application.port.SeasonalCatalogPolicy;
import com.seasonplan.reference.domain.ExecutionRuleSnapshot;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/** Reads the active deployment catalog; no execution values are defaulted. */
public final class ConfiguredExecutionRules {
  private static final String PREFIX = "seasonplan.execution-rules.";
  private final Environment environment;
  private final SeasonalCatalogPolicy catalog;

  /** Constructor for educational fixtures; runtime composition selects the policy explicitly. */
  public ConfiguredExecutionRules(Environment environment) {
    this(
        environment,
        environment.acceptsProfiles(Profiles.of("prod"))
            ? null
            : new EducationalSeasonalCatalogPolicy());
  }

  /** Creates configured execution rules from the supplied environment and catalog. */
  public ConfiguredExecutionRules(Environment environment, SeasonalCatalogPolicy catalog) {
    this.environment = environment;
    this.catalog = catalog;
  }

  /** Returns the snapshot for execution. */
  public ExecutionRuleSnapshot snapshot() {
    try {
      String version = required("version");
      Set<String> events =
          Arrays.stream(required("required-events").split(",", -1))
              .map(String::trim)
              .collect(Collectors.toUnmodifiableSet());
      Map<String, ExecutionRuleSnapshot.MetricSettings> metrics = new LinkedHashMap<>();
      for (MetricDefinition metric : MetricDefinition.requiredPlanMetrics()) {
        String prefix = "metrics." + metric.key() + ".";
        metrics.put(
            metric.key(),
            new ExecutionRuleSnapshot.MetricSettings(
                new BigDecimal(required(prefix + "tolerance")),
                required(prefix + "owner"),
                Long.parseLong(required(prefix + "response-seconds"))));
      }
      if (catalog == null) {
        throw new ReferenceUnavailableException("seasonal-catalog");
      }
      var configured = catalog.current();
      var snapshot =
          new ExecutionRuleSnapshot(
              version, metrics, events, configured.seasons(), configured.version());
      if (environment.acceptsProfiles(Profiles.of("prod"))
          && !snapshot.hasApprovedSeasonalCatalog()) {
        throw new ReferenceUnavailableException("seasonal-catalog");
      }
      return snapshot;
    } catch (ReferenceUnavailableException error) {
      throw error;
    } catch (RuntimeException ex) {
      throw new IllegalStateException(
          "Complete valid versioned seasonplan.execution-rules configuration "
              + "is required before creating a plan",
          ex);
    }
  }

  private String required(String key) {
    String value = environment.getProperty(PREFIX + key);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("missing " + PREFIX + key);
    }
    return value.trim();
  }
}
