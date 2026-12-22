package com.seasonplan.ritual.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.ritual.adapter.out.fake.EducationalRitualAuthority;
import com.seasonplan.ritual.api.RitualCommands;
import com.seasonplan.ritual.application.port.RitualStartRepository;
import com.seasonplan.ritual.domain.RitualSession;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonApprovalEvidence;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.shared.domain.DomainValidationException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EducationalRitualCommandTest {
  @Test
  void startRequiresAndConsumesCurrentChiefSanction() {
    var engine = mock(RitualService.class);
    var starts = mock(RitualStartRepository.class);
    var seasons = mock(SeasonQueries.class);
    var approvals = mock(SeasonApprovalEvidence.class);
    CommandTransaction tx =
        new CommandTransaction() {
          public <T> T execute(UUID id, java.util.function.Supplier<T> work) {
            return work.get();
          }

          public <T> T create(java.util.function.Supplier<T> work) {
            return work.get();
          }
        };
    var service =
        new RitualCommandService(
            engine, starts, seasons, tx, new EducationalRitualAuthority(), approvals);
    var actor =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    var request = new RitualCommands.Start(UUID.randomUUID(), UUID.randomUUID());
    var plan = mock(SeasonFacts.class);
    when(plan.id()).thenReturn(request.planId());
    when(plan.materialRevision()).thenReturn(3L);
    when(seasons.get(request.planId())).thenReturn(plan);
    assertThatThrownBy(() -> service.start(request, actor))
        .isInstanceOf(DomainValidationException.class);
    verifyNoInteractions(engine);
    var sanction = mock(SeasonApprovalEvidence.LaunchSanction.class);
    var sanctionId = UUID.randomUUID();
    when(sanction.id()).thenReturn(sanctionId);
    when(approvals.currentSanction(request.planId(), 3L)).thenReturn(Optional.of(sanction));
    var participant = new RitualSession.Participant("fairy", "lead", Instant.EPOCH);
    var session =
        RitualSession.start(
            UUID.randomUUID(),
            request.planId(),
            1,
            actor.userId().toString(),
            Instant.EPOCH,
            List.of(participant));
    when(engine.start(request.planId(), ActorRole.TALENT_COORDINATOR, actor.userId().toString()))
        .thenReturn(session);
    var receipt = service.start(request, actor);
    assertThat(receipt.approvedRevision()).isEqualTo(3);
    verify(starts).insert(receipt, sanctionId);
    when(starts.usedChiefSanction(sanctionId)).thenReturn(true);
    assertThatThrownBy(() -> service.start(request, actor))
        .isInstanceOf(DomainValidationException.class);
  }
}
