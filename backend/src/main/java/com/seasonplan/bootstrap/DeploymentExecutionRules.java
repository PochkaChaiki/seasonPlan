package com.seasonplan.bootstrap;

import com.seasonplan.reference.adapter.out.configuration.ConfiguredExecutionRules;
import com.seasonplan.reference.domain.ExecutionRuleSnapshot;
import com.seasonplan.response.adapter.out.configuration.ConfiguredIncidentRuleProvider;
import com.seasonplan.response.domain.MagicIncident;

/**
 * Validates cross-capability deployment configuration before a new plan pins its execution rules.
 */
public final class DeploymentExecutionRules {
  private final ConfiguredExecutionRules executionRules;
  private final ConfiguredIncidentRuleProvider incidentRules;

  /** Creates deployment execution rules from the supplied execution rules and incident rules. */
  public DeploymentExecutionRules(
      ConfiguredExecutionRules executionRules, ConfiguredIncidentRuleProvider incidentRules) {
    this.executionRules = executionRules;
    this.incidentRules = incidentRules;
  }

  /** Returns the snapshot for deployment execution. */
  public ExecutionRuleSnapshot snapshot() {
    try {
      for (var type : MagicIncident.Type.values()) {
        incidentRules.severityFor(type);
      }
      return executionRules.snapshot();
    } catch (com.seasonplan.reference.api.ReferenceUnavailableException error) {
      throw error;
    } catch (RuntimeException ex) {
      throw new IllegalStateException(
          "Complete valid versioned seasonplan.execution-rules configuration "
              + "is required before creating a plan",
          ex);
    }
  }
}
