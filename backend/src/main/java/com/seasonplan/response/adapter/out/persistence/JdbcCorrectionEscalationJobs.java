package com.seasonplan.response.adapter.out.persistence;

import com.seasonplan.response.application.port.CorrectionEscalationJobs;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** PostgreSQL implementation of the correction escalation jobs contract. */
public final class JdbcCorrectionEscalationJobs implements CorrectionEscalationJobs {
  private final JdbcTemplate jdbc;

  /** Creates a JDBC correction escalation jobs with the supplied JDBC. */
  public JdbcCorrectionEscalationJobs(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Schedules eligible correction escalation jobs that are not already tracked. */
  public void seed(Instant now) {
    jdbc.update(
        "insert into correction_escalation_jobs(subject_id,season_plan_id,"
            + "next_run) select s.id,s.season_plan_id,? from correction_actions "
            + "s join season_plans p on p.id=s.season_plan_id where s.canonical "
            + "and p.id in (select id from operational_season_plan_ids) "
            + "and s.status not in ('DONE','CANCELLED') and p.status not in "
            + "('COMPLETED','ARCHIVED','CANCELLED') and not exists(select 1 from "
            + "correction_escalation_jobs j where j.subject_id=s.id) order by "
            + "s.id limit 100 on conflict do nothing",
        Timestamp.from(now));
  }

  /** Claims the correction escalation. */
  public Optional<Claim> claim(Instant now) {
    return jdbc
        .query(
            "with candidate as (select subject_id from "
                + "correction_escalation_jobs where not finished and next_run<=? and "
                + "(lease_until is null or lease_until<=?) "
                + "and season_plan_id in (select id from operational_season_plan_ids) "
                + "order by next_run,"
                + "subject_id for update skip locked limit 1) update "
                + "correction_escalation_jobs j set claim_token=?,lease_until=?,"
                + "attempts=attempts+1 from candidate c where "
                + "j.subject_id=c.subject_id returning j.subject_id,j.season_plan_id,"
                + "j.claim_token",
            (rs, n) ->
                new Claim(
                    rs.getObject(1, UUID.class),
                    rs.getObject(2, UUID.class),
                    rs.getObject(3, UUID.class)),
            Timestamp.from(now),
            Timestamp.from(now),
            UUID.randomUUID(),
            Timestamp.from(now.plusSeconds(120)))
        .stream()
        .findFirst();
  }

  /** Rejects a missing or invalid claim. */
  public void requireClaim(Claim claim, Instant now) {
    if (jdbc.queryForObject(
            "select count(*) from (select subject_id from "
                + "correction_escalation_jobs where subject_id=? and claim_token=? "
                + "and lease_until>? for update) held",
            Integer.class,
            claim.subjectId(),
            claim.token(),
            Timestamp.from(now))
        != 1) {
      throw new IllegalStateException("deadline claim expired");
    }
  }

  /** Completes the correction escalation. */
  public void complete(Claim claim, Instant next, boolean finished, String receipt, Instant now) {
    if (!org.springframework.transaction.support.TransactionSynchronizationManager
        .isActualTransactionActive()) {
      throw new IllegalStateException("deadline receipt requires command transaction");
    }
    int inserted =
        jdbc.update(
            "insert into correction_escalation_receipts(claim_token,subject_id,"
                + "season_plan_id,receipt,recorded_at) select claim_token,subject_id,"
                + "season_plan_id,?,? from correction_escalation_jobs where "
                + "subject_id=? and claim_token=? and lease_until>?",
            receipt,
            Timestamp.from(now),
            claim.subjectId(),
            claim.token(),
            Timestamp.from(now));
    if (inserted != 1) {
      throw new IllegalStateException("deadline claim lost");
    }
    jdbc.update(
        "update correction_escalation_jobs set next_run=?,finished=?,"
            + "claim_token=null,lease_until=null,last_error=null where "
            + "subject_id=? and claim_token=?",
        Timestamp.from(next),
        finished,
        claim.subjectId(),
        claim.token());
  }

  /** Records failure for the correction escalation. */
  public void fail(Claim claim, Instant now) {
    jdbc.update(
        "update correction_escalation_jobs set "
            + "next_run=?::timestamptz+least(300,30*attempts)*interval '1 "
            + "second',claim_token=null,lease_until=null,"
            + "last_error='POLICY_OR_DELIVERY_UNAVAILABLE' where subject_id=? "
            + "and claim_token=?",
        Timestamp.from(now),
        claim.subjectId(),
        claim.token());
  }
}
