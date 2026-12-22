package com.seasonplan.pollen.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.pollen.api.LocalPollenQueries;
import com.seasonplan.pollen.domain.ReservationReceipt;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the local pollen queries contract. */
@Repository
public class JdbcLocalPollenQueries implements LocalPollenQueries {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  /** Creates JDBC local pollen queries from the supplied JDBC and mapper. */
  public JdbcLocalPollenQueries(JdbcTemplate jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper;
  }

  @Override
  public Snapshot localSnapshot(UUID planId, long materialRevision) {
    return jdbc.queryForObject(
        """
        select transaction_timestamp() as as_of, r.id, r.created_at, r.receipt::text,
               exists (select 1 from pollen_operations where season_plan_id = ?
                   and state in ('DISPATCHED','UNKNOWN','RECEIVED')) as reservation_pending,
               exists (select 1 from pollen_consumption_operations where season_plan_id = ?
                   and state not in ('APPLIED','DENIED')) as consumption_pending,
               (select sum((c.receipt->>'amount')::numeric) from pollen_consumption_operations c
                 where c.season_plan_id = ? and c.state = 'APPLIED') as recorded_grams
          from (values (1)) snapshot(n)
          left join lateral (
              select id, created_at, receipt from pollen_operations
               where season_plan_id = ? and material_revision = ? and state = 'APPLIED'
               order by created_at desc, id desc limit 1
          ) r on true
        """,
        (rs, row) ->
            new Snapshot(
                rs.getTimestamp("as_of").toInstant(),
                materialRevision,
                reservation(rs),
                rs.getBigDecimal("recorded_grams"),
                rs.getBoolean("reservation_pending"),
                rs.getBoolean("consumption_pending")),
        planId,
        planId,
        planId,
        planId,
        materialRevision);
  }

  private ReservationObservation reservation(ResultSet rs) throws SQLException {
    UUID id = rs.getObject("id", UUID.class);
    if (id == null) {
      return null;
    }
    try {
      return new ReservationObservation(
          id,
          rs.getTimestamp("created_at").toInstant(),
          mapper.readValue(rs.getString("receipt"), ReservationReceipt.class));
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("invalid persisted reservation receipt", error);
    }
  }
}
