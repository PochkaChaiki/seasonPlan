package com.seasonplan.reference.application.port;

import com.seasonplan.reference.api.CalendarEvidence;
import java.time.Instant;

/** Owner-approved freshness and trusted rule/scope requirements. No default maximum age. */
public interface CalendarEvidencePolicy {
  String version();

  void requireAcceptable(CalendarEvidence evidence, Instant now);
}
