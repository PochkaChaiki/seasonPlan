package com.seasonplan.season.api;

import java.util.Objects;
import java.util.UUID;

/** Season-owned transitions. Calls join the same season command transaction as the caller. */
public interface SeasonLifecycle {
  /** Facts from the validated, persisted ritual outcome, not a request's assertion. */
  record RitualEvidence(UUID ritualId, UUID seasonPlanId, boolean successful) {
    public RitualEvidence {
      Objects.requireNonNull(ritualId);
      Objects.requireNonNull(seasonPlanId);
    }
  }

  /** Facts from a validated report snapshot and its approval record. */
  record ReportEvidence(
      UUID reportId, UUID seasonPlanId, boolean approved, boolean criticalIncidents) {
    public ReportEvidence {
      Objects.requireNonNull(reportId);
      Objects.requireNonNull(seasonPlanId);
    }
  }

  /** Evidence used to verify metric correction. */
  record MetricCorrectionEvidence(
      UUID seasonPlanId,
      UUID metricId,
      UUID incidentId,
      UUID correctionId,
      long targetRevision,
      String ruleVersion,
      String assessmentPolicyVersion) {
    public MetricCorrectionEvidence {
      Objects.requireNonNull(seasonPlanId);
      Objects.requireNonNull(metricId);
      Objects.requireNonNull(incidentId);
      Objects.requireNonNull(correctionId);
      if (targetRevision < 0
          || ruleVersion == null
          || ruleVersion.isBlank()
          || assessmentPolicyVersion == null
          || assessmentPolicyVersion.isBlank()) {
        throw new IllegalArgumentException("versioned metric correction evidence is required");
      }
    }
  }

  /** Activates the season lifecycle. */
  void activate(UUID planId, RitualEvidence evidence, String actorId);

  /** Completes the season lifecycle. */
  void complete(UUID planId, ReportEvidence evidence, String actorId);

  /** Archives the season lifecycle. */
  void archive(UUID planId, ReportEvidence evidence, String actorId);

  /** Called only after the response domain has established a critical incident. */
  void enterEmergency(UUID planId, String actorId);

  /** Called by response after storing the approved assessment's incident and corrective action. */
  void enterMetricCorrection(UUID planId, MetricCorrectionEvidence evidence, String actorId);
}
