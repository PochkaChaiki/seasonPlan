package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.pollen.api.PollenTreeUnavailableException;
import com.seasonplan.pollen.application.PollenService;
import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.pollen.domain.PollenReservation;
import com.seasonplan.season.application.SeasonQueryService;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PollenDurableCommandTest {
  @Test
  void recoveryContractExposesOperationIdCommandWithoutMutableOwnerResult() throws Exception {
    var command =
        com.seasonplan.pollen.api.PollenOperations.class.getMethod(
            "reconcileOperation", UUID.class, ActorRole.class, String.class);
    assertThat(command.getReturnType()).isEqualTo(com.seasonplan.pollen.api.ReservationFacts.class);
  }

  @Test
  void provenFakeCapacityDenialIsTerminalNotUnknown() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.DRAFT);
    var store = new com.seasonplan.pollen.adapter.out.fake.InMemoryPollenIntentRepository();
    var service =
        new PollenService(
            new SeasonQueryService(f.plans),
            new com.seasonplan.pollen.adapter.out.fake.FakePollenTreeClient(
                java.math.BigDecimal.ONE),
            () -> f.outbox,
            f.transactions,
            f.audit,
            f.clock,
            store,
            () -> {},
            new com.seasonplan.pollen.adapter.out.fake.EducationalPollenWarningPolicy(),
            com.seasonplan.season.api.EmergencyRestrictions.unconfigured(),
            evidence -> {});
    assertThatThrownBy(
            () ->
                service.requestReservation(
                    f.plan.id(), UUID.randomUUID(), 100, ActorRole.POLLEN_GUARDIAN, "guardian"))
        .isInstanceOf(com.seasonplan.pollen.application.port.PollenProviderRejectedException.class);
    assertThat(store.hasUnresolved(f.plan.id())).isFalse();
  }

  @Test
  void legacyIntegerAdapterRejectsFractionalCommandsWithoutBlockingWholeGramReplay() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.DRAFT);
    var engine = new com.seasonplan.pollen.adapter.out.fake.FakePollenTreeClient(BigDecimal.TEN);
    var client = mock(PollenTreeClient.class, CALLS_REAL_METHODS);
    doAnswer(
            call ->
                engine.requestReservation(
                    call.getArgument(0),
                    call.getArgument(1),
                    call.<Integer>getArgument(2),
                    call.getArgument(3)))
        .when(client)
        .requestReservation(any(), any(), anyInt(), any());
    doAnswer(
            call ->
                engine.confirmReservation(
                    call.getArgument(0),
                    call.<Integer>getArgument(1),
                    call.getArgument(2),
                    call.getArgument(3)))
        .when(client)
        .confirmReservation(any(), anyInt(), any(), any());
    when(client.findById(any())).thenAnswer(call -> engine.findById(call.getArgument(0)));
    var store = new com.seasonplan.pollen.adapter.out.fake.InMemoryPollenIntentRepository();
    var service =
        new PollenService(
            new SeasonQueryService(f.plans),
            client,
            () -> f.outbox,
            f.transactions,
            f.audit,
            f.clock,
            store,
            () -> {},
            new com.seasonplan.pollen.adapter.out.fake.EducationalPollenWarningPolicy(),
            com.seasonplan.season.api.EmergencyRestrictions.unconfigured(),
            evidence -> {});
    assertThatThrownBy(
            () ->
                service.requestReservation(
                    f.plan.id(),
                    UUID.randomUUID(),
                    new BigDecimal("1.001"),
                    ActorRole.POLLEN_GUARDIAN,
                    "guardian"))
        .isInstanceOf(com.seasonplan.pollen.application.port.PollenProviderRejectedException.class);
    assertThat(store.hasUnresolved(f.plan.id())).isFalse();
    verify(client, never()).requestReservation(any(), any(), anyInt(), any());
    UUID key = UUID.randomUUID();
    var pending =
        service.requestReservation(
            f.plan.id(), key, new BigDecimal("2.000"), ActorRole.POLLEN_GUARDIAN, "guardian");
    assertThat(
            service
                .requestReservation(f.plan.id(), key, 2, ActorRole.POLLEN_GUARDIAN, "guardian")
                .id())
        .isEqualTo(pending.id());
    assertThatThrownBy(
            () ->
                service.confirmReservation(
                    pending.id(),
                    new BigDecimal("1.001"),
                    "ok",
                    ActorRole.POLLEN_GUARDIAN,
                    "guardian"))
        .isInstanceOf(com.seasonplan.pollen.application.port.PollenProviderRejectedException.class);
    assertThat(store.hasUnresolved(f.plan.id())).isFalse();
    verify(client, never()).confirmReservation(any(), anyInt(), any(), any());
    var next =
        service.requestReservation(
            f.plan.id(), UUID.randomUUID(), 2, ActorRole.POLLEN_GUARDIAN, "guardian");
    service.confirmReservation(next.id(), 2, "ok", ActorRole.POLLEN_GUARDIAN, "guardian");
    service.confirmReservation(
        next.id(), new BigDecimal("2.000"), "ok", ActorRole.POLLEN_GUARDIAN, "guardian");
    verify(client, times(2)).requestReservation(eq(f.plan.id()), any(), eq(2), eq("guardian"));
    verify(client, times(1)).confirmReservation(next.id(), 2, "ok", "guardian");
    assertThat(engine.capacity().availableGrams()).isEqualByComparingTo("8");
  }

  @Test
  void uncertainRequestReplayMustNotIssueAnotherMutation() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.DRAFT);
    var client = mock(PollenTreeClient.class);
    var service =
        PollenTestServices.create(
            new SeasonQueryService(f.plans),
            client,
            () -> f.outbox,
            f.transactions,
            f.audit,
            f.clock);
    UUID key = UUID.randomUUID();
    when(client.requestReservation(
            eq(f.plan.id()), any(UUID.class), eq(BigDecimal.valueOf(100)), eq("guardian")))
        .thenThrow(new PollenTreeUnavailableException("response lost"));
    for (int i = 0; i < 2; i++) {
      assertThatThrownBy(
              () ->
                  service.requestReservation(
                      f.plan.id(), key, 100, ActorRole.POLLEN_GUARDIAN, "guardian"))
          .isInstanceOf(PollenTreeUnavailableException.class);
    }
    verify(client, times(1))
        .requestReservation(
            eq(f.plan.id()), any(UUID.class), eq(BigDecimal.valueOf(100)), eq("guardian"));
  }

  @Test
  void acceptedDecisionSurvivesAuditFailureAndRetryCompletesLocally() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.DRAFT);
    var client = mock(PollenTreeClient.class);
    var audit = mock(AuditTrail.class);
    final var service =
        PollenTestServices.create(
            new SeasonQueryService(f.plans),
            client,
            () -> f.outbox,
            f.transactions,
            audit,
            f.clock);
    UUID id = UUID.randomUUID();
    var pending = new PollenReservation(id, f.plan.id(), 100);
    var confirmed = new PollenReservation(id, f.plan.id(), 100);
    confirmed.confirm(100, "ok", "guardian");
    when(client.requestReservation(
            eq(f.plan.id()), any(UUID.class), eq(BigDecimal.valueOf(100)), eq("guardian")))
        .thenReturn(pending);
    when(client.confirmReservation(id, BigDecimal.valueOf(100), "ok", "guardian"))
        .thenReturn(confirmed);
    service.requestReservation(
        f.plan.id(), UUID.randomUUID(), 100, ActorRole.POLLEN_GUARDIAN, "guardian");
    var failure = new IllegalStateException("audit unavailable");
    when(audit.appendOnce(
            any(UUID.class),
            eq(f.plan.id()),
            eq(AuditAction.POLLEN_RESERVATION_CONFIRMED),
            eq("guardian"),
            anyString()))
        .thenThrow(failure)
        .thenReturn(null);
    assertThatThrownBy(
            () -> service.confirmReservation(id, 100, "ok", ActorRole.POLLEN_GUARDIAN, "guardian"))
        .isSameAs(failure);
    assertThat(
            service
                .confirmReservation(id, 100, "ok", ActorRole.POLLEN_GUARDIAN, "guardian")
                .status())
        .isEqualTo(com.seasonplan.pollen.domain.PollenReservationStatus.CONFIRMED);
    verify(client, times(1)).confirmReservation(id, BigDecimal.valueOf(100), "ok", "guardian");
  }
}
