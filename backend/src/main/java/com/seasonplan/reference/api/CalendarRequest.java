package com.seasonplan.reference.api;

import com.seasonplan.shared.domain.SeasonSchedule;
import com.seasonplan.shared.domain.TimeWindow;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reference-owned calendar input. Invalid draft values remain available for domain validation. */
public record CalendarRequest(
    String seasonType,
    List<String> targetTerritories,
    List<TimeWindow> timeWindows,
    Map<String, String> naturalPhenomenonParameters,
    Map<String, Double> targetClimateMetrics,
    SeasonSchedule schedule) {
  /** Initializes the calendar request and validates its inputs. */
  public CalendarRequest(
      String seasonType,
      List<String> targetTerritories,
      List<TimeWindow> timeWindows,
      Map<String, String> naturalPhenomenonParameters,
      Map<String, Double> targetClimateMetrics) {
    this(
        seasonType,
        targetTerritories,
        timeWindows,
        naturalPhenomenonParameters,
        targetClimateMetrics,
        null);
  }

  /** Initializes the calendar request and validates its inputs. */
  public CalendarRequest {
    targetTerritories =
        Collections.unmodifiableList(
            new ArrayList<>(targetTerritories == null ? List.of() : targetTerritories));
    timeWindows =
        Collections.unmodifiableList(
            new ArrayList<>(timeWindows == null ? List.of() : timeWindows));
    naturalPhenomenonParameters =
        Collections.unmodifiableMap(
            new LinkedHashMap<>(
                naturalPhenomenonParameters == null ? Map.of() : naturalPhenomenonParameters));
    targetClimateMetrics =
        Collections.unmodifiableMap(
            new LinkedHashMap<>(targetClimateMetrics == null ? Map.of() : targetClimateMetrics));
  }
}
