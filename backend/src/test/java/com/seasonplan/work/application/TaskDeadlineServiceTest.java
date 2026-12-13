package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.application.port.TaskDeadlineJobs;
import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class TaskDeadlineServiceTest {
  private final TaskDeadlineJobs jobs = mock(TaskDeadlineJobs.class);
  private final MagicTaskRepository subjects = mock(MagicTaskRepository.class);
  private final SeasonQueries seasons = mock(SeasonQueries.class);
  private final CommandTransaction tx = mock(CommandTransaction.class);
  private final NotificationOutbox outbox = mock(NotificationOutbox.class);
  private final AuditTrail audit = mock(AuditTrail.class);
  private final FairyAssignmentRepository assignments = mock(FairyAssignmentRepository.class);
  private final ParticipantAccountLink accounts = mock(ParticipantAccountLink.class);
  private final UserReferenceQueries users = mock(UserReferenceQueries.class);
  private final SeasonFacts season = mock(SeasonFacts.class);
  private final UUID planId = UUID.randomUUID();
  private final UUID taskId = UUID.randomUUID();
  private final Instant now = Instant.parse("2026-03-29T10:00:00Z");
  private final TaskDeadlineJobs.Claim claim =
      new TaskDeadlineJobs.Claim(taskId, planId, UUID.randomUUID());
  private final TaskDeadlineService worker =
      new TaskDeadlineService(
          jobs,
          subjects,
          seasons,
          tx,
          outbox,
          audit,
          new EducationalTaskDeadlinePolicy(assignments, accounts, users, ZoneOffset.UTC),
          Clock.fixed(now, ZoneOffset.UTC));

  @BeforeEach
  void setUp() {
    when(jobs.claim(now)).thenReturn(Optional.of(claim));
    when(seasons.get(planId)).thenReturn(season);
    when(season.status()).thenReturn(SeasonPlanStatus.ACTIVE);
    when(subjects.findById(taskId))
        .thenReturn(Optional.of(task(now.plusSeconds(86400), MagicTaskStatus.READY)));
    when(tx.execute(eq(planId), any()))
        .thenAnswer(call -> ((java.util.function.Supplier<?>) call.getArgument(1)).get());
  }

  @Test
  void dueNoticeAndItsAuditReceiptCompleteInTheGuardedPlanTransaction() {
    assertThat(worker.runOne()).isTrue();
    var event = ArgumentCaptor.forClass(NotificationOutbox.Event.class);
    var order = inOrder(tx, jobs, subjects, outbox, audit);
    order.verify(tx).execute(eq(planId), any());
    order.verify(jobs).requireClaim(claim, now);
    order.verify(subjects).findById(taskId);
    order.verify(outbox).enqueue(event.capture());
    order
        .verify(audit)
        .appendForObject(
            eq(planId),
            eq(taskId.toString()),
            eq(AuditAction.TASK_DEADLINE_EVALUATED),
            eq("system:task-deadline"),
            contains("policy=educational-task-deadline-v1"));
    order
        .verify(jobs)
        .complete(
            eq(claim),
            eq(now.plusSeconds(86400)),
            eq(true),
            contains("notice=" + event.getValue().deduplicationKey()),
            eq(now));
    assertThat(event.getValue().recipients()).containsExactly("TALENT_COORDINATOR");
    assertThat(event.getValue().channels())
        .containsExactlyInAnyOrder(
            NotificationOutbox.Channel.IN_APP, NotificationOutbox.Channel.EMAIL);
    assertThat(event.getValue().type()).isEqualTo("TASK_DEADLINE_EVALUATED");
    assertThat(event.getValue().occurredAt()).isEqualTo(now);
    verify(jobs, never()).fail(any(), any());
  }

  @Test
  void unchangedDeadlineAndReplayProduceOneOutboxKeyButChangedDeadlineProducesAnother() {
    worker.runOne();
    worker.runOne();
    when(subjects.findById(taskId))
        .thenReturn(Optional.of(task(now.plusSeconds(3600), MagicTaskStatus.READY)));
    worker.runOne();
    // Returning to a previously notified deadline must not make a new event either.
    when(subjects.findById(taskId))
        .thenReturn(Optional.of(task(now.plusSeconds(86400), MagicTaskStatus.READY)));
    worker.runOne();
    var events = ArgumentCaptor.forClass(NotificationOutbox.Event.class);
    verify(outbox, times(4)).enqueue(events.capture());
    var keys =
        events.getAllValues().stream().map(NotificationOutbox.Event::deduplicationKey).toList();
    assertThat(new HashSet<>(keys)).hasSize(2);
    assertThat(keys.get(0)).isEqualTo(keys.get(1)).isEqualTo(keys.get(3));
    assertThat(keys.get(2)).isNotEqualTo(keys.get(0));
  }

  @Test
  void earlierPollingSchedulesFutureEvaluationWithoutSendingNotice() {
    when(subjects.findById(taskId))
        .thenReturn(Optional.of(task(now.plusSeconds(86460), MagicTaskStatus.READY)));
    worker.runOne();
    verifyNoInteractions(outbox);
    verify(jobs).complete(eq(claim), eq(now.plusSeconds(60)), eq(false), anyString(), eq(now));
    verify(audit)
        .appendForObject(
            eq(planId),
            eq(taskId.toString()),
            eq(AuditAction.TASK_DEADLINE_EVALUATED),
            eq("system:task-deadline"),
            anyString());
  }

  @Test
  void terminalTasksAndSeasonsFinishWithoutOutboxOrPolicyRecipientReads() {
    for (MagicTaskStatus status : List.of(MagicTaskStatus.COMPLETED, MagicTaskStatus.CANCELLED)) {
      when(subjects.findById(taskId)).thenReturn(Optional.of(task(now.plusSeconds(60), status)));
      worker.runOne();
    }
    when(subjects.findById(taskId))
        .thenReturn(Optional.of(task(now.plusSeconds(60), MagicTaskStatus.READY)));
    for (SeasonPlanStatus status : List.of(SeasonPlanStatus.COMPLETED, SeasonPlanStatus.ARCHIVED)) {
      when(season.status()).thenReturn(status);
      worker.runOne();
    }
    verifyNoInteractions(outbox, assignments, accounts, users, audit);
    verify(jobs, times(4))
        .complete(eq(claim), eq(now), eq(true), startsWith("terminal-no-notification"), eq(now));
  }

  @Test
  void expiredClaimCannotReadOrNotifyAndDeliveryFailureUsesTheExistingRetryPath() {
    doThrow(new IllegalStateException("expired")).when(jobs).requireClaim(claim, now);
    assertThat(worker.runOne()).isTrue();
    verifyNoInteractions(subjects, outbox, audit);
    verify(jobs).fail(claim, now);
    doNothing().when(jobs).requireClaim(claim, now);
    doThrow(new IllegalStateException("outbox unavailable")).when(outbox).enqueue(any());
    worker.runOne();
    verifyNoInteractions(audit);
    verify(jobs, times(2)).fail(claim, now);
    verify(jobs, never()).complete(any(), any(), anyBoolean(), anyString(), any());
  }

  private MagicTask task(Instant deadline, MagicTaskStatus status) {
    var end = LocalDateTime.ofInstant(deadline, ZoneOffset.UTC);
    var task =
        new MagicTask(
            "Task", "Description", "talent", new TimeWindow(end.minusDays(2), end), status);
    task.setId(taskId);
    task.setSeasonPlanId(planId);
    return task;
  }
}
