package com.seasonplan.reference.application;

import com.seasonplan.reference.api.CalendarEvidence;
import com.seasonplan.reference.application.port.CalendarEvidencePolicy;
import java.time.Instant;

public final class UnavailableCalendarEvidencePolicy implements CalendarEvidencePolicy {
  public String version() {
    throw new com.seasonplan.reference.api.ReferenceUnavailableException("calendar-freshness");
  }

  public void requireAcceptable(CalendarEvidence value, Instant now) {
    throw new com.seasonplan.reference.api.ReferenceUnavailableException("calendar-freshness");
  }
}
