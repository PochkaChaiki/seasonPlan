package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.work.api.*;
import com.seasonplan.work.application.port.AssignmentReplacementRepository;
import java.sql.Timestamp;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcAssignmentReplacementRepository implements AssignmentReplacementRepository {
  private final JdbcTemplate jdbc;

  public JdbcAssignmentReplacementRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<ReplacementFacts> find(UUID id) {
    return jdbc
        .query(
            "select * from work_assignment_replacements where operation_id = ?",
            (rs, row) ->
                new ReplacementFacts(
                    new ReplacementRequest(
                        rs.getObject("operation_id", UUID.class),
                        rs.getObject("task_id", UUID.class),
                        rs.getObject("old_assignment_id", UUID.class),
                        rs.getString("participant_id")),
                    rs.getObject("new_assignment_id", UUID.class),
                    rs.getString("actor_id"),
                    rs.getTimestamp("replaced_at").toInstant(),
                    rs.getString("policy_version")),
            id)
        .stream()
        .findFirst();
  }

  public void insert(ReplacementFacts f) {
    jdbc.update(
        "insert into work_assignment_replacements(operation_id, task_id, old_assignment_id, new_assignment_id, participant_id, actor_id, replaced_at, policy_version) values (?, ?, ?, ?, ?, ?, ?, ?)",
        f.request().operationId(),
        f.request().taskId(),
        f.request().assignmentId(),
        f.newAssignmentId(),
        f.request().participantId(),
        f.actorId(),
        Timestamp.from(f.replacedAt()),
        f.policyVersion());
  }
}
