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

  /** Origin of a non-authoritative calendar check. */
  enum PreviewSource {
    MOCK,
    PROVIDER
  }

  /** Findings only; a preview is never a receipt. */
  record Preview(PreviewSource source, List<String> findings) {
    public Preview {
      findings = List.copyOf(findings);
    }
  }

  /** Checks the supplied scope without issuing evidence. */
  default Preview preview(CalendarRequest request) {
    throw new ReferenceUnavailableException("calendar-provider");
  }

  /** Assesses the natural calendar validation. */
  default Assessment assess(CalendarRequest request) {
    return new Assessment(validate(request), null);
  }

  /** Validates the natural calendar validation. */
  List<String> validate(CalendarRequest request);
}
