package com.seasonplan.reference.api;

import java.util.List;

/** Validates reference-owned calendar data and returns an immutable list of calendar errors. */
public interface NaturalCalendarValidation {
  record Assessment(List<String> findings, ReferenceData.Receipt receipt) {
    public Assessment {
      findings = List.copyOf(findings);
    }
  }

  default Assessment assess(CalendarRequest request) {
    return new Assessment(validate(request), null);
  }

  List<String> validate(CalendarRequest request);
}
