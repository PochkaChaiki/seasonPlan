package com.seasonplan.response.application.port;

import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;
import java.util.Set;

/** Approved timing/recipients and constrained system actor. No educational cadence is a default. */
public interface CorrectionEscalationPolicy {
  /** Outcome and supporting details of the correction escalation policy check. */
  record Decision(
      String actorId,
      String noticeKey,
      Set<String> recipients,
      String message,
      Instant nextRun,
      boolean finished) {
    public Decision {
      if (actorId == null
          || actorId.isBlank()
          || noticeKey == null
          || noticeKey.isBlank()
          || message == null
          || nextRun == null) {
        throw new IllegalArgumentException("deadline evidence required");
      }
      recipients = Set.copyOf(recipients);
    }
  }

  /** Returns the version identifier for correction escalation. */
  String version();

  /** Evaluates the supplied facts for correction escalation. */
  Decision evaluate(CorrectionAction subject, SeasonFacts season, Instant now);
}
