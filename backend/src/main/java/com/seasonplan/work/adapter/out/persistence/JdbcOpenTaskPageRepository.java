package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.WorkDiscovery.OpenAssignment;
import com.seasonplan.work.api.WorkDiscovery.OpenTask;
import com.seasonplan.work.api.WorkDiscovery.Scope;
import com.seasonplan.work.application.port.OpenTaskPageRepository;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads open work and its scoped assignments in one PostgreSQL statement. */
@Repository
public class JdbcOpenTaskPageRepository implements OpenTaskPageRepository {
  private final JdbcTemplate jdbc;

  /** Creates the open task projection adapter. */
  public JdbcOpenTaskPageRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public QueryPage<OpenTask> page(String participantId, Scope scope, QueryPage.Request page) {
    boolean own = scope == Scope.OWN;
    // Page tasks before reading their assignment details, so multiple roles do not take slots.
    var rows =
        jdbc.query(
            """
            with task_page as (
                select t.id, t.title, t.required_talent, t.category, t.status, t.starts_at,
                       t.ends_at, p.season_type, p.status as season_status
                from magic_tasks t join season_plans p on p.id = t.season_plan_id
                where p.status in ('APPROVED', 'RITUAL_READY', 'ACTIVE')
                  and t.status in ('TODO', 'READY', 'BLOCKED')
                  and case when ? then exists (
                      select 1 from fairy_assignments a where a.magic_task_id = t.id
                        and a.fairy_id = ? and a.status in ('PROPOSED', 'CONFIRMED')
                  ) else not exists (
                      select 1 from fairy_assignments a where a.magic_task_id = t.id
                        and a.status <> 'SUPERSEDED'
                  ) end
                order by t.id limit ? offset ?
            )
            select t.*, own.ids, own.roles, own.statuses
            from task_page t
            cross join lateral (
                select array_agg(a.id::text order by a.id) ids,
                       array_agg(a.role::text order by a.id) roles,
                       array_agg(a.status::text order by a.id) statuses
                from fairy_assignments a
                where ? and a.magic_task_id = t.id and a.fairy_id = ?
                  and a.status in ('PROPOSED', 'CONFIRMED')
            ) own
            order by t.id
            """,
            this::task,
            own,
            participantId,
            page.limit() + 1,
            page.offset(),
            own,
            participantId);
    return new QueryPage<>(
        rows.subList(0, Math.min(rows.size(), page.limit())), rows.size() > page.limit());
  }

  private OpenTask task(ResultSet row, int index) throws SQLException {
    return new OpenTask(
        row.getObject("id", UUID.class),
        row.getString("title"),
        row.getString("required_talent"),
        row.getString("category"),
        MagicTaskStatus.valueOf(row.getString("status")),
        new TimeWindow(
            row.getTimestamp("starts_at").toLocalDateTime(),
            row.getTimestamp("ends_at").toLocalDateTime()),
        row.getString("season_type"),
        SeasonPlanStatus.valueOf(row.getString("season_status")),
        assignments(row));
  }

  private List<OpenAssignment> assignments(ResultSet row) throws SQLException {
    Array ids = row.getArray("ids");
    if (ids == null) {
      return List.of();
    }
    var assignmentIds = strings(ids);
    var roles = strings(row.getArray("roles"));
    var statuses = strings(row.getArray("statuses"));
    var assignments = new ArrayList<OpenAssignment>(assignmentIds.length);
    for (int i = 0; i < assignmentIds.length; i++) {
      assignments.add(
          new OpenAssignment(
              UUID.fromString(assignmentIds[i]), roles[i], AssignmentStatus.valueOf(statuses[i])));
    }
    return assignments;
  }

  private String[] strings(Array array) throws SQLException {
    try {
      return (String[]) array.getArray();
    } finally {
      array.free();
    }
  }
}
