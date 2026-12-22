package com.seasonplan.ritual.adapter.out.persistence;

import com.seasonplan.ritual.api.RitualCommands.LaunchOutcome;
import com.seasonplan.ritual.api.RitualCommands.Start;
import com.seasonplan.ritual.api.RitualCommands.Started;
import com.seasonplan.ritual.application.port.RitualSessionRepository;
import com.seasonplan.ritual.application.port.RitualStartRepository;
import com.seasonplan.ritual.domain.RitualSession;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** PostgreSQL implementation of the ritual start repository contract. */
@Repository
public class JdbcRitualStartRepository implements RitualStartRepository {
  private final JdbcTemplate jdbc;
  private final RitualSessionRepository sessions;

  /** Creates a JDBC ritual start repository from the supplied JDBC and sessions. */
  public JdbcRitualStartRepository(JdbcTemplate jdbc, RitualSessionRepository sessions) {
    this.jdbc = jdbc;
    this.sessions = sessions;
  }

  /** Finds the started by ID. */
  public Optional<Started> find(UUID id) {
    return jdbc
        .query(
            "select * from ritual_start_operations where operation_id = ?",
            (r, n) -> {
              var session = sessions.find(r.getObject("session_id", UUID.class)).orElseThrow();
              var original =
                  RitualSession.start(
                      session.id(),
                      session.seasonPlanId(),
                      session.attempt(),
                      session.starter(),
                      session.startedAt(),
                      session.participants());
              return new Started(
                  new Start(id, session.seasonPlanId()),
                  r.getString("actor_id"),
                  r.getLong("approved_revision"),
                  r.getString("sanction_id"),
                  r.getString("policy_version"),
                  LaunchOutcome.STARTED,
                  original);
            },
            id)
        .stream()
        .findFirst();
  }

  /** Resolves the started for the supplied session. */
  public Optional<Started> forSession(UUID id) {
    return jdbc
        .query(
            "select operation_id from ritual_start_operations where session_id=?",
            (r, n) -> r.getObject(1, UUID.class),
            id)
        .stream()
        .findFirst()
        .flatMap(this::find);
  }

  /** Inserts the receipt. */
  public void insert(Started receipt, UUID chiefSanctionId) {
    jdbc.update(
        """
        insert into ritual_start_operations(operation_id, session_id, actor_id, approved_revision, sanction_id, policy_version, chief_sanction_id)
        values (?, ?, ?, ?, ?, ?, ?)
        """,
        receipt.request().operationId(),
        receipt.session().id(),
        receipt.actorId(),
        receipt.approvedRevision(),
        receipt.sanctionId(),
        receipt.policyVersion(),
        chiefSanctionId);
  }

  /** Reports whether the ritual start is used chief sanction. */
  public boolean usedChiefSanction(UUID sanctionId) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "select exists(select 1 from ritual_start_operations where chief_sanction_id = ?)",
            Boolean.class,
            sanctionId));
  }

  /** Reports whether the ritual start has a chief sanction. */
  public boolean hasChiefSanction(UUID sessionId) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "select exists(select 1 from ritual_start_operations where "
                + "session_id = ? and chief_sanction_id is not null)",
            Boolean.class,
            sessionId));
  }
}
