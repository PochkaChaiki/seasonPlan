package com.seasonplan.reference.adapter.out.http;

import com.seasonplan.reference.api.CalendarEvidence;
import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.shared.http.TrustedJsonClient;
import java.time.Clock;
import java.util.List;

/** PROPOSED calendar-v1 mapping; stub verification does not prove provider support. */
public final class RestNaturalCalendarClient
    implements com.seasonplan.reference.application.port.CalendarEvidenceClient {
  private final TrustedJsonClient http;
  private final Clock clock;

  /** Creates a REST natural calendar client from the supplied HTTP and clock. */
  public RestNaturalCalendarClient(TrustedJsonClient http, Clock clock) {
    this.http = http;
    this.clock = clock;
  }

  /** Input for REST natural calendar client. */
  public record Input(String contractVersion, CalendarRequest request) {}

  /** Evaluates the supplied facts for natural calendar. */
  public CalendarEvidence evaluate(CalendarRequest request) {
    var result =
        http.post(
            "/api/v1/calendar/validations",
            new Input("calendar-v1-proposed", request),
            CalendarEvidence.class);
    result.requireScope(request, clock.instant());
    return result;
  }

  /** Validates the natural calendar. */
  public List<String> validate(CalendarRequest request) {
    return evaluate(request).findings();
  }
}
