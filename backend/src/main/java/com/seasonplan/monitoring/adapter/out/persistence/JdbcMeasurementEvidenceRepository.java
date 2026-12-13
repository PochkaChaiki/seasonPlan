package com.seasonplan.monitoring.adapter.out.persistence;

import com.seasonplan.monitoring.api.MetricIngestion.*;
import com.seasonplan.monitoring.application.port.MeasurementEvidenceRepository;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcMeasurementEvidenceRepository implements MeasurementEvidenceRepository {
  private final JdbcTemplate jdbc;

  public JdbcMeasurementEvidenceRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<Evidence> find(UUID id) {
    return jdbc
        .query(
            "select e.*,m.source,m.source_event_id,m.metric_key,m.unit,m.metric_value,m.measured_at from measurement_evidence e join climate_metrics m on m.id=e.metric_id where e.metric_id=?",
            (r, n) ->
                new Evidence(
                    id,
                    new Observation(
                        r.getString("territory"),
                        r.getString("source"),
                        r.getString("source_event_id"),
                        r.getString("source_version"),
                        r.getString("metric_key"),
                        r.getString("unit"),
                        r.getBigDecimal("metric_value"),
                        r.getTimestamp("measured_at").toInstant()),
                    r.getTimestamp("received_at").toInstant(),
                    r.getString("actor_id"),
                    r.getLong("target_revision"),
                    r.getString("rule_version"),
                    r.getString("policy_version")),
            id)
        .stream()
        .findFirst();
  }

  public void insert(Evidence e) {
    jdbc.update(
        "insert into measurement_evidence(metric_id,territory,source_version,received_at,actor_id,target_revision,rule_version,policy_version) values (?,?,?,?,?,?,?,?)",
        e.metricId(),
        e.observation().territory(),
        e.observation().sourceVersion(),
        Timestamp.from(e.receivedAt()),
        e.actorId(),
        e.targetRevision(),
        e.ruleVersion(),
        e.policyVersion());
  }
}
