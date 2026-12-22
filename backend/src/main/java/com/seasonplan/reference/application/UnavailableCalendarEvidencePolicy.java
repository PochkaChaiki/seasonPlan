package com.seasonplan.reference.application;

import com.seasonplan.reference.api.CalendarEvidence;
import com.seasonplan.reference.application.port.CalendarEvidencePolicy;
import java.time.Instant;

/** Fail-closed fallback when calendar evidence policy is not configured. */
public final class UnavailableCalendarEvidencePolicy implements CalendarEvidencePolicy {
  /** Returns the version identifier for calendar evidence. */
  public String version() {
    throw new com.seasonplan.reference.api.ReferenceUnavailableException("calendar-freshness");
  }

  /** Checks the acceptable before allowing the operation. */
  public void requireAcceptable(CalendarEvidence value, Instant now) {
    throw new com.seasonplan.reference.api.ReferenceUnavailableException("calendar-freshness");
  }
}
