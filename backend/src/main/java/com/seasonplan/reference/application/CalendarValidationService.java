package com.seasonplan.reference.application;

import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.NaturalCalendarValidation;
import com.seasonplan.reference.application.port.NaturalCalendarClient;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.shared.domain.ValidationSupport;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Keeps the external calendar port private and snapshots adapter results at the public boundary.
 */
public final class CalendarValidationService implements NaturalCalendarValidation {
  private final NaturalCalendarClient client;

  /** Creates a calendar validation service with the supplied client. */
  public CalendarValidationService(NaturalCalendarClient client) {
    this.client = Objects.requireNonNull(client);
  }

  @Override
  public Preview preview(CalendarRequest request) {
    var errors = new LinkedHashMap<String, List<String>>();
    if (blank(request.seasonType())) {
      ValidationSupport.add(errors, "seasonType", "season type is required");
    }
    if (request.targetTerritories().isEmpty()
        || request.targetTerritories().stream().anyMatch(CalendarValidationService::blank)) {
      ValidationSupport.add(errors, "targetTerritories", "target territory names are required");
    }
    if (request.timeWindows().isEmpty()) {
      ValidationSupport.add(errors, "timeWindows", "at least one time window is required");
    }
    for (var window : request.timeWindows()) {
      requireInterval(errors, "timeWindows", window);
    }
    if (request.schedule() != null) {
      requireInterval(errors, "schedule.seasonPeriod", request.schedule().seasonPeriod());
      requireInterval(errors, "schedule.launchWindow", request.schedule().launchWindow());
      requireInterval(errors, "schedule.completionWindow", request.schedule().completionWindow());
    }
    if (request.naturalPhenomenonParameters().isEmpty()
        || request.naturalPhenomenonParameters().entrySet().stream()
            .anyMatch(entry -> blank(entry.getKey()) || blank(entry.getValue()))) {
      ValidationSupport.add(
          errors,
          "naturalPhenomenonParameters",
          "phenomenon parameter names and values are required");
    }
    if (request.targetClimateMetrics().isEmpty()
        || request.targetClimateMetrics().entrySet().stream()
            .anyMatch(
                entry ->
                    blank(entry.getKey())
                        || entry.getValue() == null
                        || !Double.isFinite(entry.getValue()))) {
      ValidationSupport.add(errors, "targetClimateMetrics", "finite climate targets are required");
    }
    ValidationSupport.throwIfAny(errors);
    return client.preview(request);
  }

  private static boolean blank(String value) {
    return value == null || value.isBlank();
  }

  private static void requireInterval(
      Map<String, List<String>> errors, String field, TimeWindow window) {
    if (window == null
        || window.start() == null
        || window.end() == null
        || !window.start().isBefore(window.end())) {
      ValidationSupport.add(errors, field, "start must be before end");
    }
  }

  @Override
  public Assessment assess(CalendarRequest request) {
    return client.assess(request);
  }

  @Override
  public List<String> validate(CalendarRequest request) {
    return List.copyOf(client.validate(request));
  }
}
