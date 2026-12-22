package com.seasonplan.response.application;

import com.seasonplan.response.application.port.CorrectionEscalationPolicy;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.IncidentResponsePolicy;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;
import java.util.Set;

/**
 * Uses the existing daily overdue levels and recipients; no notice is sent at the deadline itself.
 */
public final class EducationalCorrectionEscalationPolicy implements CorrectionEscalationPolicy {
  /** Returns the version identifier for correction escalation. */
  public String version() {
    return "educational-correction-escalation-v1";
  }

  /** Evaluates the supplied facts for correction escalation. */
  public Decision evaluate(CorrectionAction subject, SeasonFacts season, Instant now) {
    if (!subject.overdue(now)) {
      return new Decision(
          "system:correction-escalation",
          "waiting",
          Set.of(),
          "Waiting for deadline",
          subject.deadline().plusSeconds(1),
          false);
    }
    long level = IncidentResponsePolicy.escalationLevel(subject, now);
    return new Decision(
        "system:correction-escalation",
        "overdue-" + level,
        IncidentResponsePolicy.overdueRecipients(subject.owner()),
        "Просрочено: " + subject.description(),
        subject.deadline().plusSeconds(level * 86400 + 1),
        false);
  }
}
