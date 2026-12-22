package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.shared.adapter.out.persistence.JdbcPage;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantProvisionConflictException;
import com.seasonplan.work.api.ParticipantProvisionConflictException.Code;
import com.seasonplan.work.api.ParticipantProvisioning.EligibleAccount;
import com.seasonplan.work.application.port.ParticipantProvisionRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the participant provision repository contract. */
@Repository
public class JdbcParticipantProvisionRepository implements ParticipantProvisionRepository {
  private static final String ENABLED_PARTICIPANT_ACCOUNT =
      """
      from users u join user_roles r on r.user_id = u.id
      where u.enabled and r.role = ?
      """;
  private final JdbcTemplate jdbc;

  /** Creates a JDBC participant provision repository with the supplied JDBC. */
  public JdbcParticipantProvisionRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public QueryPage<EligibleAccount> eligibleAccounts(QueryPage.Request page) {
    return new JdbcPage(
            "select u.id, u.display_name "
                + ENABLED_PARTICIPANT_ACCOUNT
                + "and not exists (select 1 from work_participant_accounts "
                + "where account_id = u.id)",
            ActorRole.FAIRY_PARTICIPANT.name())
        .read(
            jdbc,
            (rs, row) -> new EligibleAccount(rs.getObject(1, UUID.class), rs.getString(2)),
            "u.display_name, u.id",
            page);
  }

  @Override
  public void insert(
      ParticipantFacts facts, UUID accountId, String actorId, Instant time, String policyVersion) {
    requireUnusedParticipantId(facts.id());
    if (accountId != null) {
      lockEligibleAccount(accountId);
    }
    if (jdbc.update(
            "insert into work_participants(id, display_name) values (?, ?) on conflict do nothing",
            facts.id(),
            facts.displayName())
        == 0) {
      throw participantIdUnavailable();
    }
    for (String talent : facts.talents()) {
      jdbc.update(
          "insert into work_participant_talents(participant_id, talent) values (?, ?)",
          facts.id(),
          talent);
    }
    for (var window : facts.availability()) {
      jdbc.update(
          "insert into work_participant_availability(participant_id, "
              + "starts_at, ends_at) values (?, ?, ?)",
          facts.id(),
          Timestamp.valueOf(window.start()),
          Timestamp.valueOf(window.end()));
    }
    if (accountId != null) {
      linkAccount(facts.id(), accountId);
    }
    jdbc.update(
        "insert into work_participant_provisions(participant_id, "
            + "account_id, actor_id, provisioned_at, policy_version) values "
            + "(?, ?, ?, ?, ?)",
        facts.id(),
        accountId,
        actorId,
        Timestamp.from(time),
        policyVersion);
  }

  private void requireUnusedParticipantId(String participantId) {
    // Legacy assignments can exist without directory facts. Do not bind their history to a user.
    if (Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            select exists (select 1 from work_participants where id = ?)
                or exists (select 1 from work_participant_accounts where participant_id = ?)
                or exists (select 1 from fairy_assignments where fairy_id = ?)
            """,
            Boolean.class,
            participantId,
            participantId,
            participantId))) {
      throw participantIdUnavailable();
    }
  }

  private void lockEligibleAccount(UUID accountId) {
    if (jdbc.queryForList(
            "select u.id "
                + ENABLED_PARTICIPANT_ACCOUNT
                + "and u.id = ? for update of u for share of r",
            UUID.class,
            ActorRole.FAIRY_PARTICIPANT.name(),
            accountId)
        .isEmpty()) {
      throw new DomainValidationException(Map.of("accountId", List.of("account is not eligible")));
    }
    // A competing registration can commit a link while this transaction waits for the account.
    if (Boolean.TRUE.equals(
        jdbc.queryForObject(
            "select exists (select 1 from work_participant_accounts where account_id = ?)",
            Boolean.class,
            accountId))) {
      throw accountAlreadyLinked();
    }
  }

  private void linkAccount(String participantId, UUID accountId) {
    if (jdbc.update(
            "insert into work_participant_accounts(participant_id, account_id) values (?, ?) "
                + "on conflict (account_id) do nothing",
            participantId,
            accountId)
        == 0) {
      throw accountAlreadyLinked();
    }
  }

  private static ParticipantProvisionConflictException participantIdUnavailable() {
    return new ParticipantProvisionConflictException(
        Code.PARTICIPANT_ID_UNAVAILABLE, "participant ID is already in use");
  }

  private static ParticipantProvisionConflictException accountAlreadyLinked() {
    return new ParticipantProvisionConflictException(
        Code.PARTICIPANT_ACCOUNT_ALREADY_LINKED, "account is already linked to a participant");
  }
}
