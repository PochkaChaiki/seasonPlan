package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.MagicTaskStatus;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.application.port.TaskPageRepository;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.shared.adapter.out.persistence.JdbcPage;
import com.seasonplan.shared.application.QueryPage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcMagicTaskRepository implements MagicTaskRepository, TaskPageRepository {
    private final JdbcTemplate jdbc;

    public JdbcMagicTaskRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public MagicTask save(MagicTask task, String actorId) {
        int updated = jdbc.update("""
                update magic_tasks
                   set title = ?,
                       description = ?,
                       required_talent = ?,
                       starts_at = ?,
                       ends_at = ?,
                       status = ?,
                       category = ?,
                       updated_by = ?,
                       updated_at = now()
                 where id = ? and status not in ('COMPLETED', 'CANCELLED')
                """,
                task.title(),
                task.description(),
                task.requiredTalent(),
                Timestamp.valueOf(task.timeWindow().start()),
                Timestamp.valueOf(task.timeWindow().end()),
                task.status().name(),
                task.category(),
                actorId,
                task.id());
        if (updated == 0) {
            jdbc.update("""
                    insert into magic_tasks (
                        id, season_plan_id, title, description, required_talent, starts_at, ends_at,
                        status, category, created_by, updated_by
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    task.id(),
                    task.seasonPlanId(),
                    task.title(),
                    task.description(),
                    task.requiredTalent(),
                    Timestamp.valueOf(task.timeWindow().start()),
                    Timestamp.valueOf(task.timeWindow().end()),
                    task.status().name(),
                    task.category(),
                    actorId,
                    actorId);
        }
        return task;
    }

    @Override
    public Optional<MagicTask> findById(UUID id) {
        return jdbc.query("select * from magic_tasks where id = ?", this::mapTask, id).stream().findFirst();
    }

    @Override
    public List<MagicTask> findBySeasonPlanId(UUID seasonPlanId) {
        return jdbc.query("select * from magic_tasks where season_plan_id = ? order by starts_at, title, id", this::mapTask, seasonPlanId);
    }

    @Override public QueryPage<TaskFacts> search(UUID planId, MagicTaskStatus status, String talent, String assignee, QueryPage.Request page) {
        return filtered(planId, status, talent, assignee).read(jdbc, this::taskFacts, "t.id", page);
    }

    @Override public List<TaskFacts> legacySearch(UUID planId, MagicTaskStatus status, String talent, String assignee, int limit, int offset) {
        // UUID.compareTo compares two signed longs; keep the existing array route's order.
        String javaUuidOrder = "set_byte(set_byte(uuid_send(t.id), 0, get_byte(uuid_send(t.id), 0) # 128), 8, get_byte(uuid_send(t.id), 8) # 128)";
        return List.copyOf(filtered(planId, status, talent, assignee).rows(jdbc, this::taskFacts, javaUuidOrder, limit, offset));
    }

    @Override public QueryPage<TaskFacts> overdue(UUID planId, Instant asOf, QueryPage.Request page) {
        return new JdbcPage("""
                select t.* from magic_tasks t where t.season_plan_id = ?
                 and t.status not in ('COMPLETED','CANCELLED') and t.ends_at < ?
                """, planId, Timestamp.from(asOf)).read(jdbc, this::taskFacts, "t.ends_at, t.id", page);
    }

    private JdbcPage filtered(UUID planId, MagicTaskStatus status, String talent, String assignee) {
        var query = new JdbcPage("select t.* from magic_tasks t where t.season_plan_id = ?", planId);
        query.filter("t.status = ?", status == null ? null : status.name());
        query.filter("t.required_talent = ?", talent);
        query.filter("""
                exists (select 1 from fairy_assignments a where a.magic_task_id = t.id
                         and a.status <> 'SUPERSEDED' and a.fairy_id = ?)
                """, assignee);
        return query;
    }

    private TaskFacts taskFacts(ResultSet rs, int index) throws SQLException {
        return new TaskFacts(rs.getObject("id", UUID.class), rs.getObject("season_plan_id", UUID.class),
                rs.getString("title"), rs.getString("description"), rs.getString("required_talent"), window(rs),
                MagicTaskStatus.valueOf(rs.getString("status")), rs.getString("category"));
    }

    private TimeWindow window(ResultSet rs) throws SQLException {
        return new TimeWindow(rs.getTimestamp("starts_at").toLocalDateTime(), rs.getTimestamp("ends_at").toLocalDateTime());
    }

    private MagicTask mapTask(ResultSet rs, int rowNum) throws SQLException {
        MagicTask task = new MagicTask(
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("required_talent"),
                window(rs),
                MagicTaskStatus.valueOf(rs.getString("status")), rs.getString("category")
        );
        task.setId(rs.getObject("id", UUID.class));
        task.setSeasonPlanId(rs.getObject("season_plan_id", UUID.class));
        return task;
    }
}
