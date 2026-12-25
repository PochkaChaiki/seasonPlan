package com.seasonplan.season.adapter.out.persistence;

import com.seasonplan.season.api.DraftDeletionBlockedException.Reason;
import com.seasonplan.season.api.StalePlanEditException;
import com.seasonplan.season.application.port.SeasonDraftDeletionStore;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL safeguards for draft deletion. */
@Repository
public class JdbcSeasonDraftDeletionStore implements SeasonDraftDeletionStore {
  private final JdbcTemplate jdbc;

  /** Creates the draft deletion adapter. */
  public JdbcSeasonDraftDeletionStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<Reason> blocker(UUID id) {
    return Optional.ofNullable(
            jdbc.queryForObject("select season_draft_deletion_blocker(?)", String.class, id))
        .map(Reason::valueOf);
  }

  @Override
  public void tombstone(UUID id, UUID expectedVersion) {
    if (jdbc.update(
            "update season_plans set deleted_at=clock_timestamp(), edit_version=? "
                + "where id=? and deleted_at is null and edit_version=? and status='DRAFT'",
            UUID.randomUUID(),
            id,
            expectedVersion)
        != 1) {
      throw new StalePlanEditException();
    }
  }
}
