package com.seasonplan.monitoring.api;

import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.shared.application.QueryPage;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read operations for metric history. */
public interface MetricHistoryQueries {
  /** Criteria for limiting metric history queries results. */
  record Filter(MetricDefinition metric, String territory, Instant from, Instant to) {
    private static final Instant MIN = Instant.parse("0001-01-01T00:00:00Z");
    private static final Instant MAX = Instant.parse("9999-12-31T23:59:59.999999Z");

    public Filter {
      QueryPage.checkText("territory", territory, 160);
      if (outside(from) || outside(to) || (from != null && to != null && !from.isBefore(to))) {
        throw QueryPage.invalid("interval", "invalid measurement interval");
      }
    }

    private static boolean outside(Instant date) {
      return date != null && (date.isBefore(MIN) || date.isAfter(MAX));
    }
  }

  /** Assessment for metric history queries. */
  record Assessment(BigDecimal score, boolean deviating, boolean critical) {}

  /** Measurement for metric history queries. */
  record Measurement(
      UUID id,
      UUID seasonPlanId,
      MetricDefinition definition,
      String unit,
      BigDecimal value,
      BigDecimal target,
      BigDecimal tolerance,
      String source,
      String sourceEventId,
      Instant observedAt) {}

  /** Missing assessment or evidence means it was not stored. Do not infer either at read time. */
  record Item(Measurement metric, Assessment assessment, MetricIngestion.Evidence evidence) {}

  /** Returns the history for metric. */
  QueryPage<Item> history(UUID planId, Filter filter, QueryPage.Request page);

  /** Returns the latest by metric. */
  List<Item> latestByMetric(UUID planId);
}
