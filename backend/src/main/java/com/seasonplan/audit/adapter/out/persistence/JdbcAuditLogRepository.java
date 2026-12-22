package com.seasonplan.audit.adapter.out.persistence;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditLogEntry;
import com.seasonplan.audit.api.AuditQueries;
import com.seasonplan.audit.application.port.AuditLogRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the audit log repository contract. */
@Repository
public class JdbcAuditLogRepository implements AuditLogRepository, AuditQueries {
  private final JdbcTemplate jdbc;

  /** Creates a JDBC audit log repository with the supplied JDBC. */
  public JdbcAuditLogRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public AuditLogEntry append(AuditLogEntry entry) {
    int inserted =
        jdbc.update(
            """
            insert into audit_log_entries (id, season_plan_id, action, actor_id, created_at, comment, object_id)
            values (?, ?, ?, ?, ?, ?, ?)
            on conflict (id) do nothing
            """,
            entry.id(),
            entry.seasonPlanId(),
            entry.action().name(),
            entry.actorId(),
            Timestamp.from(entry.createdAt()),
            entry.comment(),
            entry.objectId());
    if (inserted == 0) {
      AuditLogEntry existing =
          jdbc
              .query("select * from audit_log_entries where id = ?", this::mapEntry, entry.id())
              .stream()
              .findFirst()
              .orElseThrow(() -> new IllegalStateException("audit replay record missing"));
      return com.seasonplan.audit.domain.AuditReplayIdentity.preserveOriginal(existing, entry);
    }
    return entry;
  }

  @Override
  public List<AuditLogEntry> entriesFor(UUID seasonPlanId) {
    return jdbc.query(
        """
        select * from audit_log_entries
         where season_plan_id = ?
         order by created_at, id
        """,
        this::mapEntry,
        seasonPlanId);
  }

  @Override
  public Page search(Filter filter) {
    return search(filter, null, false);
  }

  private Page search(Filter filter, String creator, boolean visibleOnly) {
    var sql = new StringBuilder("select * from audit_log_entries where true");
    var args = new ArrayList<>();
    if (visibleOnly) {
      sql.append(
          " and exists (select 1 from season_plans s where s.id = "
              + "audit_log_entries.season_plan_id");
      if (creator != null) {
        sql.append(" and s.created_by = ?");
        args.add(creator);
      }
      sql.append(")");
    }
    where(sql, args, "season_plan_id = ?", filter.seasonPlanId());
    where(sql, args, "coalesce(object_id, season_plan_id::text) = ?", filter.objectId());
    where(sql, args, "actor_id = ?", filter.actorId());
    where(sql, args, "action = ?", filter.action() == null ? null : filter.action().name());
    where(
        sql, args, "created_at >= ?", filter.from() == null ? null : Timestamp.from(filter.from()));
    where(sql, args, "created_at < ?", filter.to() == null ? null : Timestamp.from(filter.to()));
    sql.append(" order by created_at desc, id desc limit ? offset ?");
    args.add(filter.limit() + 1);
    args.add(filter.offset());
    List<Item> rows =
        jdbc.query(
            sql.toString(),
            (rs, index) -> {
              var entry = mapEntry(rs, index);
              return new Item(
                  entry.id(),
                  entry.seasonPlanId(),
                  entry.objectId(),
                  entry.action(),
                  entry.actorId(),
                  entry.createdAt(),
                  entry.comment(),
                  rs.getString("payload_hash"));
            },
            args.toArray());
    return new Page(
        rows.subList(0, Math.min(rows.size(), filter.limit())), rows.size() > filter.limit());
  }

  @Override
  public Page searchVisible(Filter filter, com.seasonplan.identity.api.CurrentActor actor) {
    String creator = com.seasonplan.identity.api.LifecycleAccessPolicy.planReadCreator(actor);
    return search(filter, creator, true);
  }

  private static void where(StringBuilder sql, List<Object> args, String clause, Object value) {
    if (value != null) {
      sql.append(" and ").append(clause);
      args.add(value);
    }
  }

  private AuditLogEntry mapEntry(ResultSet rs, int rowNum) throws SQLException {
    UUID planId = rs.getObject("season_plan_id", UUID.class);
    String objectId = rs.getString("object_id");
    return new AuditLogEntry(
        rs.getObject("id", UUID.class),
        planId,
        AuditAction.valueOf(rs.getString("action")),
        rs.getString("actor_id"),
        rs.getTimestamp("created_at").toInstant(),
        rs.getString("comment"),
        objectId == null && planId != null ? planId.toString() : objectId);
  }
}
