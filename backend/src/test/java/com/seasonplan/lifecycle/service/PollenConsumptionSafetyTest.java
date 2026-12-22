package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.pollen.adapter.out.fake.FakePollenTreeClient;
import com.seasonplan.pollen.adapter.out.fake.InMemoryPollenIntentRepository;
import com.seasonplan.pollen.adapter.out.persistence.SpringRemoteCommandBoundary;
import com.seasonplan.pollen.api.PollenCommandPendingException;
import com.seasonplan.pollen.api.PollenOperations;
import com.seasonplan.pollen.api.PollenPolicyUnavailableException;
import com.seasonplan.pollen.application.PollenService;
import com.seasonplan.pollen.application.port.PollenConsumptionWarningPolicy;
import com.seasonplan.pollen.application.port.PollenProviderRejectedException;
import com.seasonplan.pollen.domain.ConsumptionIntent;
import com.seasonplan.pollen.domain.PollenIntent;
import com.seasonplan.season.application.SeasonQueryService;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PollenConsumptionSafetyTest {
  final ExecutionTestFixture fixture = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
  final InMemoryPollenIntentRepository store = new InMemoryPollenIntentRepository();
  final FakePollenTreeClient provider = spy(new FakePollenTreeClient(new BigDecimal("5000")));

  PollenService service() {
    return new PollenService(
        new SeasonQueryService(fixture.plans),
        provider,
        () -> fixture.outbox,
        fixture.transactions,
        fixture.audit,
        fixture.clock,
        store,
        new SpringRemoteCommandBoundary(),
        new com.seasonplan.pollen.adapter.out.fake.EducationalPollenWarningPolicy(),
        com.seasonplan.season.api.EmergencyRestrictions.unconfigured(),
        evidence -> {});
  }

  void confirmed(UUID plan) {
    var r = provider.requestReservation(plan, UUID.randomUUID(), 100, "guardian");
    provider.confirmReservation(r.id(), 100, "ok", "guardian");
  }

  @Test
  void publicOwnerContractExposesConsumptionRecovery() {
    assertThat(
            Arrays.stream(PollenOperations.class.getMethods())
                .map(java.lang.reflect.Method::getName))
        .contains("reconcileConsumption");
  }

  @Test
  void providerEventIdentityRemainsScopedToPlan() {
    var other = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    fixture.plans.save(other.plan);
    confirmed(fixture.plan.id());
    confirmed(other.plan.id());
    var key = UUID.randomUUID();
    service()
        .recordConsumption(
            fixture.plan.id(), key, BigDecimal.ONE, ActorRole.POLLEN_GUARDIAN, "guardian");
    assertThat(
            service()
                .recordConsumption(
                    other.plan.id(), key, BigDecimal.ONE, ActorRole.POLLEN_GUARDIAN, "guardian")
                .actualGrams())
        .isEqualByComparingTo("1");
  }

  @Test
  void changedLegacyAmountDoesNotPoisonTheOriginalKeyOrRewriteAudit() {
    confirmed(fixture.plan.id());
    var key = UUID.randomUUID();
    provider.recordConsumption(fixture.plan.id(), key, new BigDecimal("80"));
    var auditId =
        UUID.nameUUIDFromBytes(
            ("pollen-consumption:" + fixture.plan.id() + ":" + key)
                .getBytes(StandardCharsets.UTF_8));
    final var original =
        fixture.audit.appendOnce(
            auditId,
            fixture.plan.id(),
            AuditAction.POLLEN_CONSUMPTION_RECORDED,
            "guardian",
            key.toString());
    clearInvocations(provider);
    assertThatThrownBy(
            () ->
                service()
                    .recordConsumption(
                        fixture.plan.id(),
                        key,
                        new BigDecimal("79"),
                        ActorRole.POLLEN_GUARDIAN,
                        "guardian"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(store.unresolvedConsumption(fixture.plan.id())).isEmpty();
    assertThat(
            service()
                .recordConsumption(
                    fixture.plan.id(),
                    key,
                    new BigDecimal("80"),
                    ActorRole.POLLEN_GUARDIAN,
                    "guardian")
                .actualGrams())
        .isEqualByComparingTo("80");
    assertThat(fixture.audit.entriesFor(fixture.plan.id())).containsExactly(original);
    verify(provider, never()).recordConsumption(any(), any(), any());
  }

  @Test
  void provenDenialIsTerminalNotAnUnknownSpend() {
    confirmed(fixture.plan.id());
    var key = UUID.randomUUID();
    doThrow(new PollenProviderRejectedException(Map.of("grams", List.of("denied"))))
        .when(provider)
        .recordConsumption(fixture.plan.id(), key, new BigDecimal("1.000"));
    for (int i = 0; i < 2; i++) {
      assertThatThrownBy(
              () ->
                  service()
                      .recordConsumption(
                          fixture.plan.id(),
                          key,
                          BigDecimal.ONE,
                          ActorRole.POLLEN_GUARDIAN,
                          "guardian"))
          .isInstanceOf(PollenProviderRejectedException.class);
    }
    assertThat(store.unresolvedConsumption(fixture.plan.id())).isEmpty();
    verify(provider, times(1)).recordConsumption(any(), any(), any());
  }

  @Test
  void unsettledReservationCannotBecomeSettledReportUsage() {
    confirmed(fixture.plan.id());
    store.insert(
        new PollenIntent(
            UUID.randomUUID(),
            new PollenIntent.Payload(
                PollenIntent.Kind.REQUEST,
                fixture.plan.id(),
                fixture.plan.materialRevision(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                100,
                null,
                "guardian"),
            PollenIntent.State.UNKNOWN,
            null,
            null,
            fixture.now));
    clearInvocations(provider);
    assertThatThrownBy(() -> service().usage(fixture.plan.id()))
        .isInstanceOf(PollenCommandPendingException.class);
    verify(provider, never()).summary(any());
  }

  @Test
  void missingOutboxFailsBeforeAnyProviderAccess() {
    var missing =
        new PollenService(
            new SeasonQueryService(fixture.plans),
            provider,
            () -> null,
            fixture.transactions,
            fixture.audit,
            fixture.clock,
            store,
            new SpringRemoteCommandBoundary(),
            new com.seasonplan.pollen.adapter.out.fake.EducationalPollenWarningPolicy(),
            com.seasonplan.season.api.EmergencyRestrictions.unconfigured(),
            evidence -> {});
    assertThatThrownBy(
            () ->
                missing.recordConsumption(
                    fixture.plan.id(),
                    UUID.randomUUID(),
                    BigDecimal.ONE,
                    ActorRole.POLLEN_GUARDIAN,
                    "guardian"))
        .isInstanceOf(RuntimeException.class);
    verifyNoInteractions(provider);
  }

  @Test
  void missingConfirmedAgreementCannotDispatch() {
    var key = UUID.randomUUID();
    assertThatThrownBy(
            () ->
                service()
                    .recordConsumption(
                        fixture.plan.id(),
                        key,
                        BigDecimal.ONE,
                        ActorRole.POLLEN_GUARDIAN,
                        "guardian"))
        .isInstanceOf(DomainValidationException.class);
    verify(provider, never()).recordConsumption(any(), any(), any());
  }

  @Test
  void ambientEntryIsRejectedBeforeAnyProviderReadOrMutation() {
    org.springframework.transaction.support.TransactionSynchronizationManager
        .setActualTransactionActive(true);
    try {
      assertThatThrownBy(
              () ->
                  service()
                      .recordConsumption(
                          fixture.plan.id(),
                          UUID.randomUUID(),
                          BigDecimal.ONE,
                          ActorRole.POLLEN_GUARDIAN,
                          "guardian"))
          .isInstanceOf(IllegalStateException.class);
      verifyNoInteractions(provider);
    } finally {
      org.springframework.transaction.support.TransactionSynchronizationManager
          .setActualTransactionActive(false);
    }
  }

  @Test
  void warningPolicyUnavailableBeforeDispatchAndCapturedVersionSurvivesReceiptReconciliation() {
    var warningPolicy = mock(PollenConsumptionWarningPolicy.class);
    var owner =
        new PollenService(
            new SeasonQueryService(fixture.plans),
            provider,
            () -> fixture.outbox,
            fixture.transactions,
            fixture.audit,
            fixture.clock,
            store,
            new SpringRemoteCommandBoundary(),
            warningPolicy,
            com.seasonplan.season.api.EmergencyRestrictions.unconfigured(),
            evidence -> {});
    var key = UUID.randomUUID();
    assertThatThrownBy(
            () ->
                owner.recordConsumption(
                    fixture.plan.id(), key, BigDecimal.ONE, ActorRole.POLLEN_GUARDIAN, "guardian"))
        .isInstanceOf(PollenPolicyUnavailableException.class);
    verifyNoInteractions(provider);
    confirmed(fixture.plan.id());
    clearInvocations(provider);
    when(warningPolicy.version()).thenReturn("approved-warning-v1");
    when(warningPolicy.warnings(eq("approved-warning-v1"), any()))
        .thenThrow(new PollenPolicyUnavailableException("pinned-warning-v1"));
    assertThatThrownBy(
            () ->
                owner.recordConsumption(
                    fixture.plan.id(), key, BigDecimal.ONE, ActorRole.POLLEN_GUARDIAN, "guardian"))
        .isInstanceOf(PollenPolicyUnavailableException.class);
    var opId = store.unresolvedConsumption(fixture.plan.id()).orElseThrow();
    assertThat(store.findConsumption(opId).orElseThrow().state())
        .isEqualTo(ConsumptionIntent.State.RECEIVED);
    when(warningPolicy.version()).thenReturn("new-warning-v2");
    doReturn(
            List.of(
                new PollenConsumptionWarningPolicy.Notice(
                    "TEST_LIMIT", Set.of("POLLEN_GUARDIAN"), "test notice")))
        .when(warningPolicy)
        .warnings(eq("approved-warning-v1"), any());
    assertThat(
            owner.reconcileConsumption(opId, ActorRole.POLLEN_GUARDIAN, "guardian").actualGrams())
        .isEqualByComparingTo("1");
    assertThat(store.findConsumption(opId).orElseThrow().warningPolicyVersion())
        .isEqualTo("approved-warning-v1");
    assertThat(store.unresolvedConsumption(fixture.plan.id())).isEmpty();
    verify(provider, times(1)).recordConsumption(any(), any(), any());
  }
}
