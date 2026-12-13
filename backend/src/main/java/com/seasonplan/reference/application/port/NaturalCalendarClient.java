package com.seasonplan.reference.application.port;

import com.seasonplan.reference.api.CalendarRequest;
import java.util.List;

public interface NaturalCalendarClient {
  List<String> validate(CalendarRequest plan);

  default com.seasonplan.reference.api.NaturalCalendarValidation.Assessment assess(
      CalendarRequest request) {
    return new com.seasonplan.reference.api.NaturalCalendarValidation.Assessment(
        validate(request), null);
  }
}
