package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.application.port.ParticipantProvisionRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcParticipantProvisionRepository implements ParticipantProvisionRepository {
  private final JdbcTemplate jdbc;

  public JdbcParticipantProvisionRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public void insert(
      ParticipantFacts facts, UUID accountId, String actorId, Instant time, String policyVersion) {
    jdbc.update(
        "insert into work_participants(id, display_name) values (?, ?)",
        facts.id(),
        facts.displayName());
    for (String talent : facts.talents())
      jdbc.update(
          "insert into work_participant_talents(participant_id, talent) values (?, ?)",
          facts.id(),
          talent);
    for (var window : facts.availability())
      jdbc.update(
          "insert into work_participant_availability(participant_id, starts_at, ends_at) values (?, ?, ?)",
          facts.id(),
          Timestamp.valueOf(window.start()),
          Timestamp.valueOf(window.end()));
    if (accountId != null)
      jdbc.update(
          "insert into work_participant_accounts(participant_id, account_id) values (?, ?)",
          facts.id(),
          accountId);
    jdbc.update(
        "insert into work_participant_provisions(participant_id, account_id, actor_id, provisioned_at, policy_version) values (?, ?, ?, ?, ?)",
        facts.id(),
        accountId,
        actorId,
        Timestamp.from(time),
        policyVersion);
  }
}
