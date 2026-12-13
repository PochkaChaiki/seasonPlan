package com.seasonplan.monitoring.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.monitoring.api.MetricIngestion.Observation;
import com.seasonplan.monitoring.application.port.MetricAssessmentPolicy;
import com.seasonplan.monitoring.domain.ClimateMetric;
import com.seasonplan.monitoring.domain.MetricReactionPolicy;
import com.seasonplan.monitoring.domain.MetricRulePolicy;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;
import java.util.UUID;

/** Educational classification uses the existing decimal score and the season's pinned rules. */
public final class EducationalMetricAssessmentPolicy implements MetricAssessmentPolicy {
  public static final String VERSION = "educational-metric-assessment-v1";

  public void requireAvailable() {}

  public Assessment evaluate(
      SeasonFacts plan,
      Observation observation,
      UUID metricId,
      Instant receivedAt,
      CurrentActor actor) {
    var definition = ClimateMetric.definitionFor(observation.metric(), observation.unit());
    var rule = MetricRulePolicy.select(plan, definition);
    var score = ClimateMetric.score(observation.value(), rule.target(), rule.tolerance());
    boolean deviating = score.compareTo(java.math.BigDecimal.ONE) >= 0;
    boolean critical = score.compareTo(java.math.BigDecimal.valueOf(2)) >= 0;
    var metric =
        new ClimateMetric(
            metricId,
            plan.id(),
            observation.source(),
            observation.eventId(),
            definition,
            observation.value(),
            rule.target(),
            rule.tolerance(),
            score,
            observation.observedAt(),
            deviating,
            critical);
    var reaction =
        MetricReactionPolicy.evaluate(
            metric, rule.version(), rule.owner(), rule.responseTime(), receivedAt);
    return new Assessment(
        rule.target(),
        rule.tolerance(),
        score,
        deviating,
        critical,
        rule.version(),
        VERSION,
        reaction);
  }
}
