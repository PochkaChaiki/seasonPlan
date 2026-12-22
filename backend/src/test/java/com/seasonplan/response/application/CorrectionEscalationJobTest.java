package com.seasonplan.response.application;

import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.response.adapter.in.scheduling.CorrectionEscalationScheduler;
import com.seasonplan.response.application.port.CorrectionActionRepository;
import com.seasonplan.response.application.port.CorrectionEscalationJobs;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CorrectionEscalationJobTest {
  @Test
  void schedulerBoundsClaimsAndMissingPolicyCannotNotify() {
    var jobs = mock(CorrectionEscalationJobs.class);
    when(jobs.claim(any()))
        .thenReturn(
            Optional.of(
                new CorrectionEscalationJobs.Claim(
                    UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())));
    var outbox = mock(NotificationOutbox.class);
    var audit = mock(AuditTrail.class);
    var subjects = mock(CorrectionActionRepository.class);
    var subject = mock(com.seasonplan.response.domain.CorrectionAction.class);
    when(subject.status()).thenReturn(com.seasonplan.response.domain.CorrectionAction.Status.OPEN);
    when(subjects.find(any())).thenReturn(Optional.of(subject));
    var seasons = mock(SeasonQueries.class);
    var season = mock(SeasonFacts.class);
    when(season.status()).thenReturn(com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE);
    when(seasons.get(any())).thenReturn(season);
    var tx = mock(CommandTransaction.class);
    when(tx.execute(any(), any()))
        .thenAnswer(call -> ((java.util.function.Supplier<?>) call.getArgument(1)).get());
    var worker =
        new CorrectionEscalationService(
            jobs,
            subjects,
            seasons,
            tx,
            outbox,
            audit,
            new UnavailableCorrectionEscalationPolicy(),
            Clock.systemUTC());
    new CorrectionEscalationScheduler(worker).poll();
    verify(jobs).seed(any());
    verify(jobs, times(10)).claim(any());
    verify(jobs, times(10)).fail(any(), any());
    verifyNoInteractions(outbox, audit);
  }
}
