package com.seasonplan.response.api;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Applies validated metric-domain decisions inside the caller's season command transaction. */
public interface MetricReactions {
  /** Supported values for incident type. */
  enum IncidentType {
    RITUAL,
    POLLEN,
    CLIMATE,
    ASSIGNMENT,
    SECURITY
  }

  /** Allowed severity values for metric reactions. */
  enum Severity {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL
  }

  /** Incident spec for metric reactions. */
  record IncidentSpec(IncidentType type, Severity severity, String cause, String consequences) {}

  /** Correction spec for metric reactions. */
  record CorrectionSpec(String key, String description, String owner, Instant deadline) {}

  /** Alert spec for metric reactions. */
  record AlertSpec(String type, Set<String> recipients, String message) {
    public AlertSpec {
      recipients = Set.copyOf(recipients);
    }
  }

  /** Reaction for metric reactions. */
  record Reaction(
      IncidentSpec incident,
      CorrectionSpec correction,
      AlertSpec criticalAlert,
      AlertSpec correctionAlert) {
    public boolean hasIncident() {
      return incident != null;
    }

    public boolean hasCorrection() {
      return correction != null;
    }
  }

  /** Provenance of an explicit owner assessment directive, not a caller-provided transition. */
  record CorrectionTrigger(
      long targetRevision, String ruleVersion, String assessmentPolicyVersion) {}

  /** Outcome of metric reactions. */
  record Result(UUID incidentId, UUID correctionId) {}

  /** The metricId is the stable persisted measurement identity, including on retry. */
  Result react(UUID planId, UUID metricId, Reaction specification, String actorId);

  /** Returns the react. */
  Result react(
      UUID planId,
      UUID metricId,
      Reaction specification,
      CorrectionTrigger correction,
      String actorId);
}
