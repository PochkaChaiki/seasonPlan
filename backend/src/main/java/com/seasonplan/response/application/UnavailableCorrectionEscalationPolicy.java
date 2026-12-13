package com.seasonplan.response.application;

import com.seasonplan.response.application.port.CorrectionEscalationPolicy;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;

public final class UnavailableCorrectionEscalationPolicy implements CorrectionEscalationPolicy {
  public String version() {
    throw new IllegalStateException("CorrectionEscalation policy unavailable");
  }

  public Decision evaluate(CorrectionAction subject, SeasonFacts season, Instant now) {
    throw new IllegalStateException("CorrectionEscalation policy unavailable");
  }
}
