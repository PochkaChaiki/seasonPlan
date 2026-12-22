package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.work.api.AssignmentFacts;
import com.seasonplan.work.api.ExecutionFacts;
import com.seasonplan.work.api.ExecutionKind;
import com.seasonplan.work.api.ExecutionRequest;
import com.seasonplan.work.application.port.WorkExecutionRepository;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the work execution repository contract. */
@Repository
public class JdbcWorkExecutionRepository implements WorkExecutionRepository {
  private final JdbcTemplate jdbc;

  /** Creates a JDBC work execution repository with the supplied JDBC. */
  public JdbcWorkExecutionRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Finds the execution facts by ID. */
  public Optional<ExecutionFacts> find(UUID id) {
    return jdbc
        .query("select * from work_execution_events where operation_id = ?", this::map, id)
        .stream()
        .findFirst();
  }

  /** Returns the history for work execution. */
  public List<ExecutionFacts> history(UUID id) {
    return List.copyOf(
        jdbc.query(
            "select * from work_execution_events where task_id = ? order "
                + "by recorded_at, operation_id",
            this::map,
            id));
  }

  private ExecutionFacts map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
    UUID operationId = rs.getObject("operation_id", UUID.class);
    var participants =
        jdbc.query(
            "select * from work_execution_participants where operation_id "
                + "= ? order by assignment_id",
            (p, n) ->
                new AssignmentFacts(
                    p.getObject("assignment_id", UUID.class),
                    p.getObject("task_id", UUID.class),
                    p.getString("participant_id"),
                    p.getString("role"),
                    p.getString("talent"),
                    com.seasonplan.work.domain.AssignmentStatus.CONFIRMED,
                    p.getTimestamp("confirmed_at") == null
                        ? null
                        : p.getTimestamp("confirmed_at").toInstant()),
            operationId);
    return new ExecutionFacts(
        new ExecutionRequest(
            operationId,
            rs.getObject("task_id", UUID.class),
            ExecutionKind.valueOf(rs.getString("kind")),
            rs.getString("result")),
        rs.getString("actor_id"),
        rs.getTimestamp("recorded_at").toInstant(),
        rs.getString("provenance"),
        rs.getString("policy_version"),
        participants);
  }

  /** Inserts the f. */
  public void insert(ExecutionFacts f) {
    jdbc.update(
        "insert into work_execution_events(operation_id, task_id, "
            + "kind, result, actor_id, recorded_at, provenance, "
            + "policy_version) values (?, ?, ?, ?, ?, ?, ?, ?)",
        f.request().operationId(),
        f.request().taskId(),
        f.request().kind().name(),
        f.request().result(),
        f.actorId(),
        Timestamp.from(f.recordedAt()),
        f.provenance(),
        f.policyVersion());
    for (var participant : f.participants()) {
      jdbc.update(
          "insert into work_execution_participants(operation_id, "
              + "assignment_id, task_id, participant_id, role, talent, "
              + "confirmed_at) values (?, ?, ?, ?, ?, ?, ?)",
          f.request().operationId(),
          participant.id(),
          participant.magicTaskId(),
          participant.fairyId(),
          participant.role(),
          participant.talent(),
          participant.confirmedAt() == null ? null : Timestamp.from(participant.confirmedAt()));
    }
  }
}
