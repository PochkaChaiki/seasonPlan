package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.work.adapter.out.persistence.JdbcTaskDeadlineJobs;
import com.seasonplan.work.application.port.TaskDeadlineJobs;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class JdbcTaskDeadlineJobsTest {
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final JdbcTaskDeadlineJobs jobs = new JdbcTaskDeadlineJobs(jdbc);
  private final Instant now = Instant.parse("2026-03-29T10:00:00Z");
  private final TaskDeadlineJobs.Claim claim =
      new TaskDeadlineJobs.Claim(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

  @Test
  void seedRearmsChangedDeadlinesOnlyAndNeverStealsAnUnexpiredLease() {
    jobs.seed(now);
    var sql = ArgumentCaptor.forClass(String.class);
    verify(jdbc)
        .update(
            sql.capture(),
            eq(Timestamp.from(now)),
            eq(Timestamp.from(now)),
            eq(Timestamp.from(now)));
    assertThat(sql.getValue())
        .contains(
            "s.ends_at",
            "deadline_at",
            "left join task_deadline_jobs j",
            "j.deadline_at is distinct from s.ends_at",
            "j.lease_until is null or j.lease_until<=?",
            "on conflict (subject_id) do update",
            "deadline_at=excluded.deadline_at",
            "finished=false",
            "claim_token=null,lease_until=null,last_error=null",
            "task_deadline_jobs.deadline_at is distinct from excluded.deadline_at",
            "task_deadline_jobs.lease_until is null or task_deadline_jobs.lease_until<=?",
            "s.status not in ('COMPLETED','CANCELLED')",
            "p.status not in ('COMPLETED','ARCHIVED')",
            "order by s.id limit 100")
        .doesNotContain("attempts=", "delete", "receipt");
  }

  @Test
  void claimKeepsTheTwoMinuteLeaseAndRequiresTheCurrentTokenUnderLock() {
    assertThat(jobs.claim(now)).isEmpty();
    var sql = ArgumentCaptor.forClass(String.class);
    verify(jdbc)
        .query(
            sql.capture(),
            any(org.springframework.jdbc.core.RowMapper.class),
            eq(Timestamp.from(now)),
            eq(Timestamp.from(now)),
            any(UUID.class),
            eq(Timestamp.from(now.plusSeconds(120))));
    assertThat(sql.getValue())
        .contains(
            "where not finished and next_run<=?",
            "lease_until is null or lease_until<=?",
            "for update skip locked limit 1",
            "attempts=attempts+1");
    when(jdbc.queryForObject(
            anyString(),
            eq(Integer.class),
            eq(claim.subjectId()),
            eq(claim.token()),
            eq(Timestamp.from(now))))
        .thenReturn(0);
    assertThatThrownBy(() -> jobs.requireClaim(claim, now))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("claim expired");
    verify(jdbc)
        .queryForObject(
            contains("claim_token=? and lease_until>? for update"),
            eq(Integer.class),
            eq(claim.subjectId()),
            eq(claim.token()),
            eq(Timestamp.from(now)));
  }

  @Test
  void completionStoresTheCurrentDeadlineAndKeepsTheAppendOnlyClaimReceipt() {
    TransactionSynchronizationManager.setActualTransactionActive(true);
    try {
      when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
      jobs.complete(claim, now.plusSeconds(60), true, "evaluation evidence", now);
      var calls = mockingDetails(jdbc).getInvocations().stream().toList();
      assertThat(calls).hasSize(2);
      assertThat((String) calls.get(0).getArgument(0))
          .contains("insert into task_deadline_receipts", "claim_token=? and lease_until>?");
      assertThat((String) calls.get(1).getArgument(0))
          .contains(
              "deadline_at=(select ends_at from magic_tasks "
                  + "where id=task_deadline_jobs.subject_id)",
              "claim_token=null,lease_until=null,last_error=null",
              "where subject_id=? and claim_token=?");
    } finally {
      TransactionSynchronizationManager.clear();
    }
  }

  @Test
  void completionWithoutTransactionOrWithLostClaimCannotFinishJob() {
    assertThatThrownBy(() -> jobs.complete(claim, now, true, "receipt", now))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("transaction");
    verifyNoInteractions(jdbc);
    TransactionSynchronizationManager.setActualTransactionActive(true);
    try {
      assertThatThrownBy(() -> jobs.complete(claim, now, true, "receipt", now))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("claim lost");
      verify(jdbc, times(1)).update(anyString(), any(Object[].class));
    } finally {
      TransactionSynchronizationManager.clear();
    }
  }
}
