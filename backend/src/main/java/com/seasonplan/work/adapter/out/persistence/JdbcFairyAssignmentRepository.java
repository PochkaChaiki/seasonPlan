package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.shared.adapter.out.persistence.ExecutionJdbcSupport;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.FairyAssignment;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the fairy assignment repository contract. */
@Repository
public class JdbcFairyAssignmentRepository implements FairyAssignmentRepository {
  private final JdbcTemplate jdbc;

  /** Creates a JDBC fairy assignment repository with the supplied JDBC. */
  public JdbcFairyAssignmentRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public void lockParticipants(List<String> fairyIds) {
    if (!org.springframework.transaction.support.TransactionSynchronizationManager
        .isActualTransactionActive()) {
      throw new IllegalStateException("participant locks require a command transaction");
    }
    fairyIds.stream()
        .distinct()
        .sorted()
        .forEach(
            id ->
                jdbc.queryForList(
                    "select pg_advisory_xact_lock(hashtextextended(?, 0))", "assignment:" + id));
  }

  @Override
  public FairyAssignment save(FairyAssignment assignment, String actorId) {
    int updated =
        jdbc.update(
            """
            update fairy_assignments
               set fairy_id = ?,
                   role = ?,
                   talent = ?,
                   status = ?,
                   confirmed_at = ?,
                   updated_by = ?,
                   updated_at = now()
             where id = ?
            """,
            assignment.fairyId(),
            assignment.role(),
            assignment.talent(),
            assignment.status().name(),
            ExecutionJdbcSupport.timestamp(assignment.confirmedAt()),
            actorId,
            assignment.id());
    if (updated == 0) {
      jdbc.update(
          """
          insert into fairy_assignments (
              id, magic_task_id, fairy_id, role, talent, status, confirmed_at, created_by, updated_by
          ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          assignment.id(),
          assignment.magicTaskId(),
          assignment.fairyId(),
          assignment.role(),
          assignment.talent(),
          assignment.status().name(),
          ExecutionJdbcSupport.timestamp(assignment.confirmedAt()),
          actorId,
          actorId);
    }
    return assignment;
  }

  @Override
  public List<FairyAssignment> findByMagicTaskId(UUID magicTaskId) {
    return jdbc.query(
        "select * from fairy_assignments where magic_task_id = ? order by created_at, id",
        this::mapAssignment,
        magicTaskId);
  }

  @Override
  public List<FairyAssignment> findConfirmedByFairyId(String fairyId) {
    return jdbc.query(
        """
        select a.*
          from fairy_assignments a join magic_tasks t on t.id = a.magic_task_id
         where a.fairy_id = ? and a.status = 'CONFIRMED'
           and t.season_plan_id in (select id from operational_season_plan_ids)
         order by a.created_at, a.id
        """,
        this::mapAssignment,
        fairyId);
  }

  private FairyAssignment mapAssignment(ResultSet rs, int rowNum) throws SQLException {
    return new FairyAssignment(
        rs.getObject("id", UUID.class),
        rs.getObject("magic_task_id", UUID.class),
        rs.getString("fairy_id"),
        rs.getString("role"),
        rs.getString("talent"),
        AssignmentStatus.valueOf(rs.getString("status")),
        ExecutionJdbcSupport.instant(rs.getTimestamp("confirmed_at")));
  }
}
