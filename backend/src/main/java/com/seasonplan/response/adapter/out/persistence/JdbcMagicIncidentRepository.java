package com.seasonplan.response.adapter.out.persistence;

import com.seasonplan.response.api.IncidentQueries;
import com.seasonplan.response.application.port.MagicIncidentRepository;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.shared.adapter.out.persistence.ExecutionJdbcSupport;
import com.seasonplan.shared.adapter.out.persistence.JdbcPage;
import com.seasonplan.shared.application.QueryPage;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the magic incident repository contract. */
@Repository
public class JdbcMagicIncidentRepository implements MagicIncidentRepository, IncidentQueries {
  private static final String ACTIVE = " and i.status in ('OPEN','IN_PROGRESS')";
  private static final String SCOPE = " where i.canonical and i.season_plan_id = ?";
  private static final String CURRENT =
      """
      select i.*, coalesce(a.payload #>> '{command,cause}', i.cause) as current_cause,
                  coalesce(a.payload #>> '{command,consequences}', i.consequences) as current_consequences
        from magic_incidents i
        left join lateral (
            select h.payload from response_command_history h
             where h.season_plan_id = i.season_plan_id and h.incident_id = i.id and h.kind = 'UPDATE_DETAILS'
             order by h.recorded_at desc, h.operation_id desc limit 1
        ) a on true
      """;
  private final JdbcTemplate jdbc;

  /** Creates a JDBC magic incident repository with the supplied JDBC. */
  public JdbcMagicIncidentRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<MagicIncident> find(UUID id) {
    // Commands must retain the original opening evidence when writing severity or status.
    return jdbc
        .query(
            "select * from magic_incidents where id = ?",
            (rs, row) -> map(rs, "cause", "consequences"),
            id)
        .stream()
        .findFirst();
  }

  @Override
  public List<MagicIncident> forPlan(UUID planId) {
    ExecutionJdbcSupport.requireCanonical(jdbc, "magic_incidents", "season_plan_id", planId);
    return jdbc.query(CURRENT + SCOPE + " order by i.opened_at, i.id", this::current, planId);
  }

  @Override
  public QueryPage<MagicIncident> search(
      UUID planId,
      MagicIncident.Severity severity,
      MagicIncident.Status status,
      QueryPage.Request page) {
    ExecutionJdbcSupport.requireCanonical(jdbc, "magic_incidents", "season_plan_id", planId);
    var query = new JdbcPage(CURRENT + SCOPE, planId);
    query.filter("i.severity = ?", severity == null ? null : severity.name());
    query.filter("i.status = ?", status == null ? null : status.name());
    return query.read(jdbc, this::current, "i.opened_at desc, i.id desc", page);
  }

  @Override
  public QueryPage<MagicIncident> active(UUID planId, QueryPage.Request page) {
    ExecutionJdbcSupport.requireCanonical(jdbc, "magic_incidents", "season_plan_id", planId);
    return new JdbcPage(CURRENT + SCOPE + ACTIVE, planId)
        .read(jdbc, this::current, "i.opened_at desc, i.id desc", page);
  }

  @Override
  public boolean hasCriticalIncident(UUID planId) {
    ExecutionJdbcSupport.requireCanonical(jdbc, "magic_incidents", "season_plan_id", planId);
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "select exists (select 1 from magic_incidents i"
                + SCOPE
                + ACTIVE
                + " and i.severity = 'CRITICAL')",
            Boolean.class,
            planId));
  }

  @Override
  public void save(MagicIncident incident) {
    ExecutionJdbcSupport.requireCanonical(
        jdbc, "magic_incidents", "season_plan_id", incident.seasonPlanId());
    int count =
        jdbc.update(
            """
            insert into magic_incidents(id, season_plan_id, incident_type, severity, status, cause, consequences, opened_by, opened_at, canonical)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, true)
            on conflict (id) do update set severity = excluded.severity, status = excluded.status
            where magic_incidents.canonical and magic_incidents.season_plan_id = excluded.season_plan_id
              and magic_incidents.incident_type = excluded.incident_type and magic_incidents.cause = excluded.cause
              and magic_incidents.consequences = excluded.consequences and magic_incidents.opened_by = excluded.opened_by
              and magic_incidents.opened_at = excluded.opened_at
            """,
            incident.id(),
            incident.seasonPlanId(),
            incident.type().name(),
            incident.severity().name(),
            incident.status().name(),
            incident.cause(),
            incident.consequences(),
            incident.openedBy(),
            ExecutionJdbcSupport.timestamp(incident.openedAt()));
    if (count == 0) {
      throw new IllegalStateException("incident identity or original details conflict");
    }
  }

  private MagicIncident current(ResultSet rs, int row) throws SQLException {
    return map(rs, "current_cause", "current_consequences");
  }

  private MagicIncident map(ResultSet rs, String cause, String consequences) throws SQLException {
    if (!rs.getBoolean("canonical")) {
      throw new com.seasonplan.shared.application.LegacyExecutionMetadataException(
          "magic_incidents");
    }
    return new MagicIncident(
        rs.getObject("id", UUID.class),
        rs.getObject("season_plan_id", UUID.class),
        MagicIncident.Type.valueOf(rs.getString("incident_type")),
        MagicIncident.Severity.valueOf(rs.getString("severity")),
        MagicIncident.Status.valueOf(rs.getString("status")),
        rs.getString(cause),
        rs.getString(consequences),
        rs.getString("opened_by"),
        ExecutionJdbcSupport.instant(rs.getTimestamp("opened_at")));
  }
}
