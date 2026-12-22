package com.seasonplan.reference.api;

import java.util.List;

/** Validates reference-owned calendar data and returns an immutable list of calendar errors. */
public interface NaturalCalendarValidation {
  /** Assessment for natural calendar validation. */
  record Assessment(List<String> findings, ReferenceData.Receipt receipt) {
    public Assessment {
      findings = List.copyOf(findings);
    }
  }

  /** Assesses the natural calendar validation. */
  default Assessment assess(CalendarRequest request) {
    return new Assessment(validate(request), null);
  }

  /** Validates the natural calendar validation. */
  List<String> validate(CalendarRequest request);
}
