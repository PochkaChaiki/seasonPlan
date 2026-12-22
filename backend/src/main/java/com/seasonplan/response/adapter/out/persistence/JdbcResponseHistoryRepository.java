package com.seasonplan.response.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.response.api.ResponseCommands.Change;
import com.seasonplan.response.api.ResponseHistoryQueries;
import com.seasonplan.response.application.port.ResponseHistoryRepository;
import com.seasonplan.shared.adapter.out.persistence.JdbcPage;
import com.seasonplan.shared.application.QueryPage;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the response history repository contract. */
@Repository
public class JdbcResponseHistoryRepository
    implements ResponseHistoryRepository, ResponseHistoryQueries {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  /** Creates a JDBC response history repository from the supplied JDBC and mapper. */
  public JdbcResponseHistoryRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper;
  }

  /** Finds the change by ID. */
  public Optional<Change> find(UUID id) {
    return jdbc
        .query(
            "select payload::text from response_command_history where operation_id=?",
            (r, n) -> decode(r.getString(1)),
            id)
        .stream()
        .findFirst();
  }

  /** Returns the history for response history. */
  public List<Change> history(UUID plan) {
    return List.copyOf(
        jdbc.query(
            "select payload::text from response_command_history where "
                + "season_plan_id=? order by recorded_at,operation_id",
            (r, n) -> decode(r.getString(1)),
            plan));
  }

  @Override
  public QueryPage<Change> history(UUID plan, UUID incidentId, QueryPage.Request page) {
    var query =
        new JdbcPage(
            "select payload::text from response_command_history where season_plan_id = ?", plan);
    query.filter("incident_id = ?", incidentId);
    return query.read(
        jdbc, (rs, index) -> decode(rs.getString(1)), "recorded_at desc, operation_id desc", page);
  }

  /** Inserts the change. */
  public void insert(Change change) {
    jdbc.update(
        "insert into response_command_history(operation_id,season_plan_id,"
            + "kind,actor_id,recorded_at,policy_version,incident_id,action_id,"
            + "payload) values (?,?,?,?,?,?,?,?,?::jsonb)",
        change.command().operationId(),
        change.command().planId(),
        change.command().kind().name(),
        change.actorId(),
        Timestamp.from(change.recordedAt()),
        change.policyVersion(),
        change.incident() == null ? null : change.incident().id(),
        change.correction() == null ? null : change.correction().id(),
        encode(change));
  }

  private String encode(Change value) {
    try {
      return mapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("response history serialization failed", e);
    }
  }

  private Change decode(String value) {
    try {
      return mapper.readValue(value, Change.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("invalid response history", e);
    }
  }
}
