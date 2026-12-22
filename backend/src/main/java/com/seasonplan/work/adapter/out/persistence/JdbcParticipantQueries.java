package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantQueries;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the participant queries contract. */
@Repository
public class JdbcParticipantQueries implements ParticipantQueries {
  private final JdbcTemplate jdbc;

  /** Creates JDBC participant queries with the supplied JDBC. */
  public JdbcParticipantQueries(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Returns the participant facts by ID. */
  public ParticipantFacts get(String id) {
    var names =
        jdbc.query(
            "select display_name from work_participants where id = ?",
            (rs, row) -> rs.getString(1),
            id);
    if (names.isEmpty()) {
      throw new NotFoundException("participant not found: " + id);
    }
    var talents =
        jdbc.query(
            "select talent from work_participant_talents where participant_id = ? order by talent",
            (rs, row) -> rs.getString(1),
            id);
    var availability =
        jdbc.query(
            "select starts_at, ends_at from work_participant_availability "
                + "where participant_id = ? order by starts_at, ends_at",
            (rs, row) ->
                new TimeWindow(
                    rs.getTimestamp(1).toLocalDateTime(), rs.getTimestamp(2).toLocalDateTime()),
            id);
    return new ParticipantFacts(id, names.get(0), new LinkedHashSet<>(talents), availability);
  }

  /** Finds the participant facts matching the supplied criteria. */
  public List<ParticipantFacts> find(String talent, int limit, int offset) {
    if (limit < 1 || limit > 100 || offset < 0) {
      throw new com.seasonplan.shared.domain.DomainValidationException(
          Map.of("page", List.of("limit must be 1..100 and offset nonnegative")));
    }
    return jdbc
        .query(
            "select id from work_participants where (?::text is null or "
                + "exists (select 1 from work_participant_talents t where "
                + "t.participant_id = id and t.talent = ?)) order by id limit ? "
                + "offset ?",
            (rs, row) -> rs.getString(1),
            talent,
            talent,
            limit,
            offset)
        .stream()
        .map(this::get)
        .toList();
  }
}
