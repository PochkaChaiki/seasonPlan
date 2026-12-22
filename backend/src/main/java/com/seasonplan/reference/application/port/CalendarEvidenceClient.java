package com.seasonplan.reference.application.port;

import com.seasonplan.reference.api.CalendarEvidence;
import com.seasonplan.reference.api.CalendarRequest;

/** Client contract for calendar evidence. */
public interface CalendarEvidenceClient {
  /** Evaluates the supplied facts for calendar evidence. */
  CalendarEvidence evaluate(CalendarRequest request);
}
