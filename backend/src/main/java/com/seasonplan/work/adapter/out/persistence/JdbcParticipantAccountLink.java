package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.work.application.port.ParticipantAccountLink;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the participant account link contract. */
@Repository
public class JdbcParticipantAccountLink implements ParticipantAccountLink {
  private final JdbcTemplate jdbc;

  /** Creates a JDBC participant account link with the supplied JDBC. */
  public JdbcParticipantAccountLink(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<String> participantForAccount(UUID accountId) {
    return jdbc
        .query(
            "select participant_id from work_participant_accounts where account_id = ?",
            (rs, row) -> rs.getString(1),
            accountId)
        .stream()
        .findFirst();
  }

  @Override
  public Optional<UUID> accountForParticipant(String participantId) {
    return jdbc
        .query(
            "select account_id from work_participant_accounts where participant_id = ?",
            (rs, row) -> rs.getObject(1, UUID.class),
            participantId)
        .stream()
        .findFirst();
  }

  @Override
  public void recordConfirmation(UUID assignmentId, UUID accountId, Instant confirmedAt) {
    jdbc.update(
        "insert into work_participation_confirmations(assignment_id, "
            + "actor_id, confirmed_at, provenance) values (?, ?, ?, "
            + "'SELF_CONFIRMATION_V1')",
        assignmentId,
        accountId.toString(),
        Timestamp.from(confirmedAt));
  }
}
