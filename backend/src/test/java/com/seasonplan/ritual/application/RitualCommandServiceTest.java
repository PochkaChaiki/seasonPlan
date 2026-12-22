package com.seasonplan.ritual.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.ritual.api.RitualCommands;
import com.seasonplan.ritual.api.RitualPolicyUnavailableException;
import com.seasonplan.ritual.application.port.RitualAuthority;
import com.seasonplan.ritual.application.port.RitualStartRepository;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonApprovalEvidence;
import com.seasonplan.season.api.SeasonQueries;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RitualCommandServiceTest {
  @Test
  void replayReturnsOriginalReceiptWithoutStartingAgain() {
    var engine = mock(RitualService.class);
    var store = mock(RitualStartRepository.class);
    var seasons = mock(SeasonQueries.class);
    var policy = mock(RitualAuthority.class);
    CommandTransaction tx =
        new CommandTransaction() {
          public <T> T execute(UUID id, java.util.function.Supplier<T> work) {
            return work.get();
          }

          public <T> T create(java.util.function.Supplier<T> work) {
            return work.get();
          }
        };
    var actor =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    var request = new RitualCommands.Start(UUID.randomUUID(), UUID.randomUUID());
    var participant =
        new com.seasonplan.ritual.domain.RitualSession.Participant(
            "fairy", "lead", java.time.Instant.EPOCH);
    var session =
        com.seasonplan.ritual.domain.RitualSession.start(
            UUID.randomUUID(),
            request.planId(),
            1,
            actor.userId().toString(),
            java.time.Instant.EPOCH,
            List.of(participant));
    var receipt =
        new RitualCommands.Started(
            request,
            actor.userId().toString(),
            4,
            "sanction-1",
            "authority-v1",
            RitualCommands.LaunchOutcome.STARTED,
            session);
    when(store.find(request.operationId())).thenReturn(Optional.of(receipt));
    var service =
        new RitualCommandService(
            engine, store, seasons, tx, policy, mock(SeasonApprovalEvidence.class));
    assertThat(service.start(request, actor)).isEqualTo(receipt);
    assertThatThrownBy(
            () ->
                service.start(
                    new RitualCommands.Start(request.operationId(), UUID.randomUUID()), actor))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
    verifyNoInteractions(engine, seasons);
    verify(store, never()).insert(any());
    verify(store, never()).insert(any(), any());
  }

  @Test
  void diagnosticEventAndFailureUseActualActorAndPolicy() {
    var engine = mock(RitualService.class);
    var store = mock(RitualStartRepository.class);
    var seasons = mock(SeasonQueries.class);
    var policy = mock(RitualAuthority.class);
    var actor =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    var service =
        new RitualCommandService(
            engine,
            store,
            seasons,
            mock(CommandTransaction.class),
            policy,
            mock(SeasonApprovalEvidence.class));
    UUID session = UUID.randomUUID();
    service.event(new RitualCommands.ProtocolEvent(session, "DIAGNOSTIC", "observed"), actor);
    verify(engine)
        .recordEvent(
            session,
            "DIAGNOSTIC",
            "observed",
            ActorRole.TALENT_COORDINATOR,
            actor.userId().toString());
    service.finish(new RitualCommands.Finish(session, "FAILED", "actual failure"), actor);
    verifyNoInteractions(policy);
    verify(engine)
        .finishAuthorized(
            eq(session),
            eq("FAILED"),
            eq("actual failure"),
            eq(ActorRole.TALENT_COORDINATOR),
            eq(actor.userId().toString()),
            any());
  }

  @Test
  void missingLaunchPolicyCannotStartOrPersist() {
    var engine = mock(RitualService.class);
    var store = mock(RitualStartRepository.class);
    var seasons = mock(SeasonQueries.class);
    var service =
        new RitualCommandService(
            engine,
            store,
            seasons,
            mock(CommandTransaction.class),
            new UnavailableRitualAuthority(),
            mock(SeasonApprovalEvidence.class));
    var actor =
        new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR));
    assertThatThrownBy(
            () ->
                service.start(
                    new RitualCommands.Start(UUID.randomUUID(), UUID.randomUUID()), actor))
        .isInstanceOf(RitualPolicyUnavailableException.class);
    verifyNoInteractions(engine, store, seasons);
  }
}
