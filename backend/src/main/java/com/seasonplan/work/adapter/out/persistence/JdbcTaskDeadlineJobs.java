package com.seasonplan.work.adapter.out.persistence;

import com.seasonplan.work.application.port.TaskDeadlineJobs;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** PostgreSQL implementation of the task deadline jobs contract. */
public final class JdbcTaskDeadlineJobs implements TaskDeadlineJobs {
  private final JdbcTemplate jdbc;

  /** Creates a JDBC task deadline jobs with the supplied JDBC. */
  public JdbcTaskDeadlineJobs(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Schedules eligible task deadline jobs that are not already tracked. */
  public void seed(Instant now) {
    jdbc.update(
        """
        insert into task_deadline_jobs(subject_id,season_plan_id,next_run,deadline_at)
        select s.id,s.season_plan_id,?,s.ends_at
        from magic_tasks s join season_plans p on p.id=s.season_plan_id
        left join task_deadline_jobs j on j.subject_id=s.id
        where s.status not in ('COMPLETED','CANCELLED')
          and p.id in (select id from operational_season_plan_ids)
          and p.status not in ('COMPLETED','ARCHIVED')
          and (j.subject_id is null or (j.deadline_at is distinct from s.ends_at
            and (j.lease_until is null or j.lease_until<=?)))
        order by s.id limit 100
        on conflict (subject_id) do update
        set deadline_at=excluded.deadline_at,next_run=excluded.next_run,finished=false,
            claim_token=null,lease_until=null,last_error=null
        where task_deadline_jobs.deadline_at is distinct from excluded.deadline_at
          and (task_deadline_jobs.lease_until is null or task_deadline_jobs.lease_until<=?)
        """,
        Timestamp.from(now),
        Timestamp.from(now),
        Timestamp.from(now));
  }

  /** Claims the task deadline. */
  public Optional<Claim> claim(Instant now) {
    return jdbc
        .query(
            "with candidate as (select subject_id from task_deadline_jobs "
                + "where not finished and next_run<=? and (lease_until is null "
                + "or lease_until<=?) "
                + "and season_plan_id in (select id from operational_season_plan_ids) "
                + "order by next_run,subject_id for update "
                + "skip locked limit 1) update task_deadline_jobs j set "
                + "claim_token=?,lease_until=?,attempts=attempts+1 from "
                + "candidate c where j.subject_id=c.subject_id returning "
                + "j.subject_id,j.season_plan_id,j.claim_token",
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
                + "task_deadline_jobs where subject_id=? and claim_token=? and "
                + "lease_until>? for update) held",
            Integer.class,
            claim.subjectId(),
            claim.token(),
            Timestamp.from(now))
        != 1) {
      throw new IllegalStateException("deadline claim expired");
    }
  }

  /** Completes the task deadline. */
  public void complete(Claim claim, Instant next, boolean finished, String receipt, Instant now) {
    if (!org.springframework.transaction.support.TransactionSynchronizationManager
        .isActualTransactionActive()) {
      throw new IllegalStateException("deadline receipt requires command transaction");
    }
    int inserted =
        jdbc.update(
            "insert into "
                + "task_deadline_receipts(claim_token,subject_id,"
                + "season_plan_id,receipt,recorded_at) select claim_token,"
                + "subject_id,season_plan_id,?,? from task_deadline_jobs where "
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
        """
        update task_deadline_jobs set next_run=?,finished=?,
            deadline_at=(select ends_at from magic_tasks where id=task_deadline_jobs.subject_id),
            claim_token=null,lease_until=null,last_error=null
        where subject_id=? and claim_token=?
        """,
        Timestamp.from(next),
        finished,
        claim.subjectId(),
        claim.token());
  }

  /** Records failure for the task deadline. */
  public void fail(Claim claim, Instant now) {
    jdbc.update(
        "update task_deadline_jobs set "
            + "next_run=?::timestamptz+least(300,30*attempts)*interval '1 "
            + "second',claim_token=null,lease_until=null,"
            + "last_error='POLICY_OR_DELIVERY_UNAVAILABLE' where "
            + "subject_id=? and claim_token=?",
        Timestamp.from(now),
        claim.subjectId(),
        claim.token());
  }
}
