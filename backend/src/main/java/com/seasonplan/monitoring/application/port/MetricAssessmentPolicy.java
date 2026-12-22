package com.seasonplan.monitoring.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.monitoring.api.MetricIngestion.Observation;
import com.seasonplan.response.api.MetricReactions.Reaction;
import com.seasonplan.season.api.SeasonFacts;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Approved formula, classification, target provenance, source trust and responsible-owner
 * decisions.
 */
public interface MetricAssessmentPolicy {
  /** Assessment for metric assessment policy. */
  record Assessment(
      BigDecimal target,
      BigDecimal tolerance,
      BigDecimal score,
      boolean deviating,
      boolean critical,
      String ruleVersion,
      String policyVersion,
      Reaction reaction,
      boolean enterCorrection) {
    public Assessment(
        BigDecimal target,
        BigDecimal tolerance,
        BigDecimal score,
        boolean deviating,
        boolean critical,
        String ruleVersion,
        String policyVersion,
        Reaction reaction) {
      this(
          target,
          tolerance,
          score,
          deviating,
          critical,
          ruleVersion,
          policyVersion,
          reaction,
          false);
    }

    public Assessment {
      Objects.requireNonNull(target);
      Objects.requireNonNull(tolerance);
      Objects.requireNonNull(score);
      Objects.requireNonNull(reaction);
      if (tolerance.signum() <= 0
          || score.signum() < 0
          || (critical && !deviating)
          || ruleVersion == null
          || ruleVersion.isBlank()
          || policyVersion == null
          || policyVersion.isBlank()) {
        throw new IllegalArgumentException("valid versioned assessment required");
      }
      if (deviating && !reaction.hasCorrection()) {
        throw new IllegalArgumentException("deviation requires a corrective action");
      }
      if ((deviating && !hasAlert(reaction.correctionAlert()) && !reaction.hasIncident())
          || (reaction.hasIncident() && !hasAlert(reaction.criticalAlert()))) {
        throw new IllegalArgumentException("automatic response requires an alert with recipients");
      }
      if (critical
          && (reaction.incident() == null
              || reaction.incident().severity()
                  != com.seasonplan.response.api.MetricReactions.Severity.CRITICAL
              || reaction.criticalAlert() == null)) {
        throw new IllegalArgumentException(
            "critical observation requires critical incident and alert");
      }
      if (enterCorrection
          && (!deviating
              || !reaction.hasIncident()
              || !reaction.hasCorrection()
              || reaction.criticalAlert() == null)) {
        throw new IllegalArgumentException(
            "metric correction transition requires a deviation, incident, correction and alert");
      }
    }

    private static boolean hasAlert(com.seasonplan.response.api.MetricReactions.AlertSpec alert) {
      return alert != null
          && !alert.recipients().isEmpty()
          && alert.recipients().stream().noneMatch(String::isBlank)
          && alert.type() != null
          && !alert.type().isBlank()
          && alert.message() != null
          && !alert.message().isBlank();
    }
  }

  /** Rejects operations when metric assessment is unavailable. */
  void requireAvailable();

  /** Evaluates the supplied facts for metric assessment. */
  Assessment evaluate(
      SeasonFacts plan,
      Observation observation,
      UUID metricId,
      Instant receivedAt,
      CurrentActor actor);
}
