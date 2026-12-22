package com.seasonplan.season.domain;

import com.seasonplan.shared.domain.SeasonSchedule;
import com.seasonplan.shared.domain.TimeWindow;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Canonical material identity: order is not persisted, but exact values are significant. */
public record MaterialParameters(
    String seasonType,
    List<String> targetTerritories,
    List<TimeWindow> timeWindows,
    Map<String, String> naturalPhenomenonParameters,
    Map<String, Double> targetClimateMetrics,
    SeasonSchedule schedule) {
  /** Initializes the material parameters and validates its inputs. */
  public MaterialParameters(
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

  /** Initializes the material parameters and validates its inputs. */
  public MaterialParameters {
    var territories = new ArrayList<>(targetTerritories);
    territories.sort(Comparator.nullsFirst(Comparator.naturalOrder()));
    targetTerritories = Collections.unmodifiableList(territories);
    var windows = new ArrayList<>(timeWindows);
    windows.sort(
        Comparator.nullsFirst(
            Comparator.comparing(
                    TimeWindow::start, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(TimeWindow::end, Comparator.nullsFirst(Comparator.naturalOrder()))));
    timeWindows = Collections.unmodifiableList(windows);
    naturalPhenomenonParameters =
        Collections.unmodifiableMap(new LinkedHashMap<>(naturalPhenomenonParameters));
    targetClimateMetrics = Collections.unmodifiableMap(new LinkedHashMap<>(targetClimateMetrics));
  }
}
