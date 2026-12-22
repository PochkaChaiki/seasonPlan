package com.seasonplan.reference.application.port;

import com.seasonplan.reference.api.CalendarRequest;
import java.util.List;

/** Client contract for natural calendar. */
public interface NaturalCalendarClient {
  /** Validates the plan. */
  List<String> validate(CalendarRequest plan);

  /** Assesses the natural calendar. */
  default com.seasonplan.reference.api.NaturalCalendarValidation.Assessment assess(
      CalendarRequest request) {
    return new com.seasonplan.reference.api.NaturalCalendarValidation.Assessment(
        validate(request), null);
  }
}
