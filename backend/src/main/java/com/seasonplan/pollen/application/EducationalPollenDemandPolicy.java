package com.seasonplan.pollen.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.api.PollenResources.DemandInput;
import com.seasonplan.pollen.api.PollenResources.Estimate;
import com.seasonplan.pollen.application.port.PollenDemandPolicy;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** FR-06 educational formula; omitted phenomenonMultiplier means one. */
public final class EducationalPollenDemandPolicy implements PollenDemandPolicy {
  @Override
  public Estimate calculate(DemandInput input, CurrentActor actor) {
    var plan = input.plan();
    final int rate =
        switch (plan.seasonType() == null ? "" : plan.seasonType()) {
          case "SPRING" -> 10;
          case "SUMMER" -> 12;
          case "AUTUMN" -> 8;
          case "WINTER" -> 15;
          default -> throw invalid("seasonType");
        };
    if (plan.targetTerritories().isEmpty()) {
      throw invalid("targetTerritories");
    }
    var window = plan.schedule() == null ? null : plan.schedule().launchWindow();
    if (window == null
        || window.start() == null
        || window.end() == null
        || !window.start().isBefore(window.end())) {
      throw invalid("schedule.launchWindow");
    }
    BigDecimal multiplier;
    try {
      String value =
          plan.naturalPhenomenonParameters().containsKey("phenomenonMultiplier")
              ? plan.naturalPhenomenonParameters().get("phenomenonMultiplier")
              : "1";
      multiplier = new BigDecimal(value);
    } catch (NumberFormatException | NullPointerException invalid) {
      throw invalid("phenomenonMultiplier");
    }
    if (multiplier.signum() <= 0) {
      throw invalid("phenomenonMultiplier");
    }
    Duration duration = Duration.between(window.start(), window.end());
    BigDecimal nanos =
        BigDecimal.valueOf(duration.getSeconds())
            .movePointRight(9)
            .add(BigDecimal.valueOf(duration.getNano()));
    BigDecimal grams =
        nanos
            .multiply(BigDecimal.valueOf(rate))
            .multiply(BigDecimal.valueOf(plan.targetTerritories().size()))
            .multiply(multiplier)
            .divide(new BigDecimal("3600000000000"), 3, RoundingMode.HALF_UP);
    return new Estimate(grams, "educational-pollen-demand-v1");
  }

  private static DomainValidationException invalid(String field) {
    return new DomainValidationException(Map.of(field, List.of("Invalid " + field)));
  }
}
