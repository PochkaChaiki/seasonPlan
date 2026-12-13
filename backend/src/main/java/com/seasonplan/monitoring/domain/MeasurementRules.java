package com.seasonplan.monitoring.domain;

import com.seasonplan.monitoring.api.MetricIngestion.*;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.*;

public final class MeasurementRules {
  private MeasurementRules() {}

  public static void requireTerritory(SeasonFacts plan, Observation input) {
    if (!plan.targetTerritories().contains(input.territory()))
      reject("territory", "measurement territory is outside the plan");
  }

  public static void requireReplay(Evidence prior, Observation input, String actor) {
    var old = prior.observation();
    if (!old.territory().equals(input.territory())
        || !old.sourceVersion().equals(input.sourceVersion())
        || !prior.actorId().equals(actor))
      reject("sourceEventId", "measurement provenance replay conflicts");
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
