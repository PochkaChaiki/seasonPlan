package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.audit.application.AuditLogService;
import com.seasonplan.audit.application.port.AuditLogRepository;
import com.seasonplan.pollen.api.PollenTreeUnavailableException;
import com.seasonplan.pollen.application.PollenService;
import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.pollen.domain.PollenReservation;
import com.seasonplan.pollen.domain.PollenUsage;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PollenServiceReadsTest {
  private final UUID planId = UUID.randomUUID();
  private final PollenTreeClient client = mock(PollenTreeClient.class);
  private final SeasonPlanRepository plans = mock(SeasonPlanRepository.class);
  private final AuditLogRepository audits = mock(AuditLogRepository.class);
  private final CommandTransaction transactions = mock(CommandTransaction.class);
  private final PollenService pollen =
      PollenTestServices.create(
          new com.seasonplan.season.application.SeasonQueryService(plans),
          client,
          () -> {
            throw new AssertionError("reads must not resolve the consumption outbox");
          },
          transactions,
          new AuditLogService(audits, Clock.systemUTC()),
          Clock.systemUTC());

  @Test
  void latestReservationIsAlwaysReadThroughTheFacadeWithoutCachingOrLocalSideEffects() {
    var reservation = new PollenReservation(UUID.randomUUID(), planId, 100);
    when(client.findLatestBySeasonPlanId(planId))
        .thenReturn(Optional.of(reservation), Optional.empty());
    assertThat(pollen.findLatestBySeasonPlanId(planId)).containsSame(reservation);
    assertThat(pollen.findLatestBySeasonPlanId(planId)).isEmpty();
    verify(client, times(2)).findLatestBySeasonPlanId(planId);
    verifyNoInteractions(plans, audits, transactions);
  }

  @Test
  void usageReturnsTheDomainSnapshotIncludingSourceVersionAndPreservesAbsence() {
    var summary =
        new PollenTreeClient.Summary(
            UUID.randomUUID(), new BigDecimal("100"), new BigDecimal("80"), "external-v7");
    when(client.summary(planId)).thenReturn(Optional.of(summary), Optional.empty());
    assertThat(pollen.usage(planId))
        .contains(
            new PollenUsage(
                summary.reservationId(),
                summary.confirmedGrams(),
                summary.actualGrams(),
                "external-v7"));
    assertThat(pollen.usage(planId)).isEmpty();
    verify(client, times(2)).summary(planId);
    verifyNoInteractions(plans, audits, transactions);
  }

  @Test
  void externalReadFailuresPropagateRatherThanBecomingMissingData() {
    var failure = new PollenTreeUnavailableException("offline");
    when(client.findLatestBySeasonPlanId(planId)).thenThrow(failure);
    when(client.summary(planId)).thenThrow(failure);
    when(client.capacity()).thenThrow(failure);
    assertThatThrownBy(() -> pollen.findLatestBySeasonPlanId(planId)).isSameAs(failure);
    assertThatThrownBy(() -> pollen.usage(planId)).isSameAs(failure);
    assertThatThrownBy(pollen::capacity).isSameAs(failure);
    verifyNoInteractions(plans, audits, transactions);
  }
}
