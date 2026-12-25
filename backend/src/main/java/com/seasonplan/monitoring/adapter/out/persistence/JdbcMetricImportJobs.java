package com.seasonplan.monitoring.adapter.out.persistence;

import com.seasonplan.monitoring.application.port.MetricImportJobs;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** PostgreSQL implementation of the metric import jobs contract. */
public final class JdbcMetricImportJobs implements MetricImportJobs {
  private final JdbcTemplate jdbc;

  /** Creates a JDBC metric import jobs with the supplied JDBC. */
  public JdbcMetricImportJobs(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Ensures the ID. */
  public void ensure(UUID id, UUID plan, String source, int seconds, int limit, Instant now) {
    if (Boolean.TRUE.equals(
        jdbc.queryForObject(
            "select exists (select 1 from season_plans where id=? and deleted_at is not null)",
            Boolean.class,
            plan))) {
      return;
    }
    jdbc.update(
        "insert into metric_import_jobs(id,season_plan_id,source,"
            + "poll_seconds,batch_limit,next_run) values (?,?,?,?,?,?) on "
            + "conflict(id) do nothing",
        id,
        plan,
        source,
        seconds,
        limit,
        Timestamp.from(now));
    var saved = get(id);
    if (!saved.planId().equals(plan)
        || !saved.source().equals(source)
        || saved.pollSeconds() != seconds
        || saved.batchLimit() != limit) {
      throw new IllegalArgumentException("source job identity changed");
    }
  }

  /** Claims the metric import. */
  public Optional<Job> claim(Instant now) {
    return jdbc
        .query(
            "with candidate as (select id from metric_import_jobs where "
                + "next_run<=? and (lease_until is null or lease_until<=?) "
                + "and season_plan_id in (select id from operational_season_plan_ids) order by "
                + "next_run,id for update skip locked limit 1) update "
                + "metric_import_jobs j set claim_token=?,lease_until=?,"
                + "attempts=attempts+1 from candidate c where j.id=c.id returning j.*",
            this::map,
            Timestamp.from(now),
            Timestamp.from(now),
            UUID.randomUUID(),
            Timestamp.from(now.plusSeconds(120)))
        .stream()
        .findFirst();
  }

  /** Returns the job by ID. */
  public Job get(UUID id) {
    return jdbc.query("select * from metric_import_jobs where id=?", this::map, id).stream()
        .findFirst()
        .orElseThrow();
  }

  /** Rejects a missing or invalid claim. */
  public void requireClaim(Job job, Instant now) {
    if (jdbc.queryForObject(
            "select count(*) from (select id from metric_import_jobs where "
                + "id=? and claim_token=? and lease_until>? for update) held",
            Integer.class,
            job.id(),
            job.token(),
            Timestamp.from(now))
        != 1) {
      throw new IllegalStateException("source claim expired");
    }
  }

  /** Completes the metric import. */
  public void complete(Job job, String next, String policy, Instant now) {
    if (!org.springframework.transaction.support.TransactionSynchronizationManager
        .isActualTransactionActive()) {
      throw new IllegalStateException("source checkpoint requires command transaction");
    }
    int rows =
        jdbc.update(
            "update metric_import_jobs set cursor=?,policy_version=?,"
                + "next_run=?::timestamptz+poll_seconds*interval '1 second',"
                + "lease_until=null,claim_token=null,last_error=null where id=? and "
                + "claim_token=? and lease_until>?",
            next,
            policy,
            Timestamp.from(now),
            job.id(),
            job.token(),
            Timestamp.from(now));
    if (rows != 1) {
      throw new IllegalStateException("source claim lost");
    }
  }

  /** Records failure for the metric import. */
  public void fail(Job job, Instant now, String code) {
    jdbc.update(
        "update metric_import_jobs set next_run=?::timestamptz+least(300,"
            + "30*attempts)*interval '1 second',lease_until=null,"
            + "claim_token=null,last_error=? where id=? and claim_token=?",
        Timestamp.from(now),
        code,
        job.id(),
        job.token());
  }

  private Job map(ResultSet rs, int n) throws SQLException {
    return new Job(
        rs.getObject("id", UUID.class),
        rs.getObject("season_plan_id", UUID.class),
        rs.getString("source"),
        rs.getString("cursor"),
        rs.getInt("poll_seconds"),
        rs.getInt("batch_limit"),
        rs.getObject("claim_token", UUID.class),
        rs.getString("policy_version"));
  }
}
