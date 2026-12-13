package com.seasonplan.reference.application.port;

import com.seasonplan.reference.api.*;

public interface CalendarEvidenceClient {
  CalendarEvidence evaluate(CalendarRequest request);
}
