package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantProfiles.DirectoryEntry;
import com.seasonplan.work.api.ParticipantProfiles.Snapshot;
import com.seasonplan.work.application.port.ParticipantProfileRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/** Stores linked profile facts and their shared version. */
@Repository
public class JdbcParticipantProfileRepository implements ParticipantProfileRepository {
  // Read the version and facts in the same statement without multiplying the two collections.
  private static final String PROFILE =
      """
      select p.id, p.display_name, p.profile_version, l.account_id,
             f.talent, f.starts_at, f.ends_at
      from work_participants p
      join work_participant_accounts l on l.participant_id = p.id
      left join lateral (
        select t.talent, null::timestamp as starts_at, null::timestamp as ends_at
        from work_participant_talents t where t.participant_id = p.id
        union all
        select null::text, w.starts_at, w.ends_at
        from work_participant_availability w where w.participant_id = p.id
      ) f on true
      """;
  private static final String ORDER_WINDOWS = " order by f.starts_at, f.ends_at";
  private final JdbcTemplate jdbc;

  /** Creates the PostgreSQL profile adapter. */
  public JdbcParticipantProfileRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public List<DirectoryEntry> listLinked(int limit, int offset) {
    return jdbc.query(
        """
        select page.id, page.display_name, array(
          select t.talent::text from work_participant_talents t
          where t.participant_id = page.id order by t.talent
        ) as talents
        from (
          select p.id, p.display_name from work_participants p
          join work_participant_accounts l on l.participant_id = p.id
          order by p.id limit ? offset ?
        ) page order by page.id
        """,
        (rs, row) ->
            new DirectoryEntry(
                rs.getString("id"),
                rs.getString("display_name"),
                List.of((String[]) rs.getArray("talents").getArray())),
        limit,
        offset);
  }

  @Override
  public Optional<LinkedProfile> findByParticipant(String participantId) {
    return find("where p.id = ?", participantId);
  }

  @Override
  public Optional<LinkedProfile> findByAccount(UUID accountId) {
    return find("where l.account_id = ?", accountId);
  }

  private Optional<LinkedProfile> find(String filter, Object key) {
    ResultSetExtractor<Optional<LinkedProfile>> reader = this::readProfile;
    return jdbc.query(PROFILE + filter + ORDER_WINDOWS, reader, key);
  }

  private Optional<LinkedProfile> readProfile(ResultSet rs) throws SQLException {
    if (!rs.next()) {
      return Optional.empty();
    }
    String id = rs.getString("id");
    String name = rs.getString("display_name");
    UUID version = rs.getObject("profile_version", UUID.class);
    UUID accountId = rs.getObject("account_id", UUID.class);
    Set<String> talents = new HashSet<>();
    List<TimeWindow> windows = new ArrayList<>();
    do {
      String talent = rs.getString("talent");
      LocalDateTime start = rs.getObject("starts_at", LocalDateTime.class);
      if (talent != null) {
        talents.add(talent);
      } else if (start != null) {
        windows.add(new TimeWindow(start, rs.getObject("ends_at", LocalDateTime.class)));
      }
    } while (rs.next());
    return Optional.of(
        new LinkedProfile(
            new Snapshot(new ParticipantFacts(id, name, talents, windows), version), accountId));
  }

  @Override
  public boolean lockActiveActor(UUID actorId) {
    return !jdbc.queryForList(
            "select id from users where id = ? and enabled for share", UUID.class, actorId)
        .isEmpty();
  }

  @Override
  public List<WorkRequirement> unresolvedWork(String participantId) {
    return jdbc.query(
        """
        select t.required_talent, t.starts_at, t.ends_at
        from magic_tasks t join season_plans p on p.id = t.season_plan_id
        where t.status not in ('COMPLETED', 'CANCELLED')
          and p.status not in ('COMPLETED', 'ARCHIVED')
          and exists (select 1 from fairy_assignments a where a.magic_task_id = t.id
                      and a.fairy_id = ? and a.status <> 'SUPERSEDED')
        """,
        (rs, row) ->
            new WorkRequirement(
                rs.getString(1),
                new TimeWindow(
                    rs.getTimestamp(2).toLocalDateTime(), rs.getTimestamp(3).toLocalDateTime())),
        participantId);
  }

  @Override
  public boolean update(ParticipantFacts facts, UUID expectedVersion, UUID actorId) {
    var starts =
        new SqlArrayValue(
            "timestamp", facts.availability().stream().map(TimeWindow::start).toArray());
    var ends =
        new SqlArrayValue(
            "timestamp", facts.availability().stream().map(TimeWindow::end).toArray());
    return replace(
        facts.id(), expectedVersion, actorId, facts.displayName(), facts.talents(), starts, ends);
  }

  @Override
  public boolean updateTalents(
      String participantId, Set<String> talents, UUID expectedVersion, UUID actorId) {
    return replace(participantId, expectedVersion, actorId, null, talents, null, null);
  }

  private boolean replace(
      String participantId,
      UUID expectedVersion,
      UUID actorId,
      String displayName,
      Set<String> talents,
      SqlArrayValue starts,
      SqlArrayValue ends) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            select public.replace_linked_work_participant_profile(
              ?, ?, ?, ?, ?::text[], ?::timestamp[], ?::timestamp[])
            """,
            Boolean.class,
            participantId,
            expectedVersion,
            actorId,
            displayName,
            new SqlArrayValue("text", talents.toArray()),
            starts,
            ends));
  }
}
