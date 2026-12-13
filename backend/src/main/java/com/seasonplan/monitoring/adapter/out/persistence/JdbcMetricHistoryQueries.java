package com.seasonplan.monitoring.adapter.out.persistence;

import com.seasonplan.monitoring.api.MetricHistoryQueries;
import com.seasonplan.monitoring.api.MetricIngestion.Evidence;
import com.seasonplan.monitoring.api.MetricIngestion.Observation;
import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.shared.adapter.out.persistence.ExecutionJdbcSupport;
import com.seasonplan.shared.adapter.out.persistence.JdbcPage;
import com.seasonplan.shared.application.QueryPage;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcMetricHistoryQueries implements MetricHistoryQueries {
  private static final String COLUMNS =
      """
            select m.*, e.territory, e.source_version, e.received_at as evidence_received_at,
                   e.actor_id, e.target_revision, e.rule_version, e.policy_version
            """;
  private static final String CATALOG_KEYS =
      Arrays.stream(MetricDefinition.values())
          .map(MetricDefinition::key)
          .collect(Collectors.joining(","));

  private final JdbcTemplate jdbc;

  public JdbcMetricHistoryQueries(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public QueryPage<Item> history(UUID planId, Filter filter, QueryPage.Request page) {
    ExecutionJdbcSupport.requireCanonical(jdbc, "climate_metrics", "season_plan_id", planId);
    var query =
        new JdbcPage(
            COLUMNS
                + """
                from climate_metrics m left join measurement_evidence e on e.metric_id = m.id
                where m.canonical and m.season_plan_id = ?
                """,
            planId);
    query.filter("m.metric_key = ?", filter.metric() == null ? null : filter.metric().key());
    query.filter("e.territory = ?", filter.territory());
    query.filter(
        "m.measured_at >= ?", filter.from() == null ? null : Timestamp.from(filter.from()));
    query.filter("m.measured_at < ?", filter.to() == null ? null : Timestamp.from(filter.to()));
    return query.read(jdbc, this::item, "m.measured_at desc, m.id desc", page);
  }

  @Override
  public List<Item> latestByMetric(UUID planId) {
    ExecutionJdbcSupport.requireCanonical(jdbc, "climate_metrics", "season_plan_id", planId);
    return List.copyOf(
        jdbc.query(
            COLUMNS
                + """
                from unnest(string_to_array(?, ',')) as key(value)
                cross join lateral (
                    select * from climate_metrics
                     where canonical and season_plan_id = ? and metric_key = key.value
                     order by measured_at desc, id desc limit 1
                ) m
                left join measurement_evidence e on e.metric_id = m.id
                order by m.metric_key
                """,
            this::item,
            CATALOG_KEYS,
            planId));
  }

  private Item item(ResultSet rs, int row) throws SQLException {
    var metric =
        new Measurement(
            rs.getObject("id", UUID.class),
            rs.getObject("season_plan_id", UUID.class),
            MetricDefinition.forKey(rs.getString("metric_key")),
            rs.getString("unit"),
            rs.getBigDecimal("metric_value"),
            rs.getBigDecimal("target_value"),
            rs.getBigDecimal("tolerance"),
            rs.getString("source"),
            rs.getString("source_event_id"),
            rs.getTimestamp("measured_at").toInstant());
    var score = rs.getBigDecimal("assessment_score");
    var assessment =
        score == null
            ? null
            : new Assessment(
                score, rs.getBoolean("assessment_deviating"), rs.getBoolean("assessment_critical"));
    var territory = rs.getString("territory");
    var evidence =
        territory == null
            ? null
            : new Evidence(
                metric.id(),
                new Observation(
                    territory,
                    metric.source(),
                    metric.sourceEventId(),
                    rs.getString("source_version"),
                    metric.definition().key(),
                    metric.unit(),
                    metric.value(),
                    metric.observedAt()),
                rs.getTimestamp("evidence_received_at").toInstant(),
                rs.getString("actor_id"),
                rs.getLong("target_revision"),
                rs.getString("rule_version"),
                rs.getString("policy_version"));
    return new Item(metric, assessment, evidence);
  }
}
