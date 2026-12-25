package com.seasonplan.reference.application.port;

import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.NaturalCalendarValidation.Preview;
import com.seasonplan.reference.api.ReferenceUnavailableException;
import java.util.List;

/** Client contract for natural calendar. */
public interface NaturalCalendarClient {
  /** Validates the plan. */
  List<String> validate(CalendarRequest plan);

  /** Checks the supplied scope without issuing evidence. */
  default Preview preview(CalendarRequest request) {
    throw new ReferenceUnavailableException("calendar-provider");
  }

  /** Assesses the natural calendar. */
  default com.seasonplan.reference.api.NaturalCalendarValidation.Assessment assess(
      CalendarRequest request) {
    return new com.seasonplan.reference.api.NaturalCalendarValidation.Assessment(
        validate(request), null);
  }
}
