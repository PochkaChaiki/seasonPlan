package com.seasonplan.response.application;

import com.seasonplan.response.application.port.CorrectionEscalationPolicy;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;

/** Fail-closed fallback when correction escalation policy is not configured. */
public final class UnavailableCorrectionEscalationPolicy implements CorrectionEscalationPolicy {
  /** Returns the version identifier for correction escalation. */
  public String version() {
    throw new IllegalStateException("CorrectionEscalation policy unavailable");
  }

  /** Evaluates the supplied facts for correction escalation. */
  public Decision evaluate(CorrectionAction subject, SeasonFacts season, Instant now) {
    throw new IllegalStateException("CorrectionEscalation policy unavailable");
  }
}
