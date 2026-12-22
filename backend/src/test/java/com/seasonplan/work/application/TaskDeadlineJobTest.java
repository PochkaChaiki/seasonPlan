package com.seasonplan.work.application;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.work.adapter.in.scheduling.TaskDeadlineScheduler;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.work.application.port.TaskDeadlineJobs;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TaskDeadlineJobTest {
  @Test
  void schedulerBoundsClaimsAndMissingPolicyCannotNotify() {
    var jobs = mock(TaskDeadlineJobs.class);
    when(jobs.claim(any()))
        .thenReturn(
            Optional.of(
                new TaskDeadlineJobs.Claim(
                    UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())));
    var outbox = mock(NotificationOutbox.class);
    var audit = mock(AuditTrail.class);
    var subjects = mock(MagicTaskRepository.class);
    var subject = mock(com.seasonplan.work.domain.MagicTask.class);
    when(subject.status()).thenReturn(com.seasonplan.work.domain.MagicTaskStatus.READY);
    when(subjects.findById(any())).thenReturn(Optional.of(subject));
    var seasons = mock(SeasonQueries.class);
    var season = mock(SeasonFacts.class);
    when(season.status()).thenReturn(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    when(seasons.get(any())).thenReturn(season);
    var tx = mock(CommandTransaction.class);
    when(tx.execute(any(), any()))
        .thenAnswer(call -> ((java.util.function.Supplier<?>) call.getArgument(1)).get());
    var worker =
        new TaskDeadlineService(
            jobs,
            subjects,
            seasons,
            tx,
            outbox,
            audit,
            new UnavailableTaskDeadlinePolicy(),
            Clock.systemUTC());
    new TaskDeadlineScheduler(worker).poll();
    verify(jobs).seed(any());
    verify(jobs, times(10)).claim(any());
    verify(jobs, times(10)).fail(any(), any());
    verifyNoInteractions(outbox, audit);
  }
}
