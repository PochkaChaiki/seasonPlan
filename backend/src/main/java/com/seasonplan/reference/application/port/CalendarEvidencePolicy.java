package com.seasonplan.reference.application.port;

import com.seasonplan.reference.api.CalendarEvidence;
import java.time.Instant;

/** Owner-approved freshness and trusted rule/scope requirements. No default maximum age. */
public interface CalendarEvidencePolicy {
  /** Returns the version identifier for calendar evidence. */
  String version();

  /** Checks the acceptable before allowing the operation. */
  void requireAcceptable(CalendarEvidence evidence, Instant now);
}
