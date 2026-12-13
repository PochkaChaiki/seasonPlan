package com.seasonplan.season.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.lifecycle.service.DirectTestTransaction;
import com.seasonplan.lifecycle.service.SeasonPlanTestFixture;
import com.seasonplan.season.api.OperationalSeasonControl.Command;
import com.seasonplan.season.api.OperationalSeasonControl.Kind;
import com.seasonplan.season.api.OperationalSeasonControl.Receipt;
import com.seasonplan.season.application.OperationalSeasonControlService;
import com.seasonplan.season.application.port.OperationalSeasonEvidence;
import com.seasonplan.season.application.port.OperationalSeasonPolicy;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.season.domain.SeasonPlan;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class JdbcOperationalSeasonReceiptsTest {
  private final ObjectMapper mapper =
      new ObjectMapper()
          .findAndRegisterModules()
          .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
  private final JdbcOperationalSeasonReceipts receipts =
      new JdbcOperationalSeasonReceipts(jdbc, mapper);
  private final SeasonPlanRepository plans = mock(SeasonPlanRepository.class);
  private final OperationalSeasonEvidence source = mock(OperationalSeasonEvidence.class);
  private final OperationalSeasonPolicy policy = mock(OperationalSeasonPolicy.class);
  private final AuditTrail audit = mock(AuditTrail.class);
  private final Clock clock =
      Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), java.time.ZoneOffset.UTC);
  private final CurrentActor actor = new CurrentActor(UUID.randomUUID(), "operator", Set.of());
  private final SeasonPlan plan = createPlan();
  private final OperationalSeasonControlService service =
      new OperationalSeasonControlService(
          plans, receipts, new DirectTestTransaction(), source, policy, audit, clock);

  @ParameterizedTest
  @CsvSource({
    "ACTIVE,CORRECTION,ENTER_CORRECTION",
    "CORRECTION,CORRECTION,STABILIZE",
    "CORRECTION,ACTIVE,RESUME",
    "EMERGENCY,ACTIVE,RECOVER_TO_ACTIVE",
    "EMERGENCY,CORRECTION,RECOVER_TO_CORRECTION",
    "EMERGENCY,CANCELLED,CANCEL"
  })
  void readsLegacyReceiptAndReplaysOnlyTheExactCommandAndActor(
      String before, String after, Kind kind) throws Exception {
    var original = command(kind);
    var command =
        new Command(
            original.operationId(),
            plan.id(),
            UUID.randomUUID(),
            kind,
            original.reason(),
            original.stabilizationId());
    var currentVersion = plan.editVersion();
    String json =
        """
        {"command":%s,"actorId":"%s","recordedAt":"2025-01-01T00:00:00Z",
         "materialRevision":7,"before":"%s","after":"%s","resultingVersion":"%s",
         "evidence":{"readings":[],"incidents":[],"corrections":[],"rituals":[],
                     "resourceClearance":null},
         "decision":{"allowed":true,"policyVersion":"legacy-v1","rationale":"checked"}}
        """
            .formatted(
                mapper.writeValueAsString(command),
                actor.userId(),
                before,
                after,
                UUID.randomUUID());
    var row = mock(ResultSet.class);
    when(row.getString(1)).thenReturn(json);
    when(jdbc.query(
            anyString(),
            org.mockito.ArgumentMatchers.<RowMapper<Receipt>>any(),
            eq(command.operationId())))
        .thenAnswer(call -> List.of(call.<RowMapper<Receipt>>getArgument(1).mapRow(row, 0)));
    when(plans.findById(plan.id())).thenReturn(Optional.of(plan));

    var stored = receipts.find(command.operationId()).orElseThrow();
    assertThat(stored.before().name()).isEqualTo(before);
    assertThat(stored.after().name()).isEqualTo(after);
    assertThat(mapper.readTree(mapper.writeValueAsString(stored))).isEqualTo(mapper.readTree(json));
    assertThat(service.execute(command, actor)).isEqualTo(stored);
    assertThatThrownBy(
            () -> service.execute(command, new CurrentActor(UUID.randomUUID(), "other", Set.of())))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () ->
                service.execute(
                    new Command(
                        command.operationId(),
                        plan.id(),
                        command.editVersion(),
                        kind,
                        "changed reason",
                        command.stabilizationId()),
                    actor))
        .isInstanceOf(DomainValidationException.class);
    assertThat(plan.status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(plan.editVersion()).isEqualTo(currentVersion);
    verify(plans, never()).save(any());
    verify(jdbc, times(4))
        .query(
            anyString(),
            org.mockito.ArgumentMatchers.<RowMapper<Receipt>>any(),
            eq(command.operationId()));
    verifyNoMoreInteractions(jdbc);
    verifyNoInteractions(source, policy, audit);
  }

  @ParameterizedTest
  @EnumSource(Kind.class)
  void rejectsNewLegacyTransitionsWithoutReadingEvidenceOrWritingEffects(Kind kind) {
    var command = command(kind);
    when(plans.findById(plan.id())).thenReturn(Optional.of(plan));
    when(jdbc.query(
            anyString(), org.mockito.ArgumentMatchers.<RowMapper<Receipt>>any(), any(UUID.class)))
        .thenReturn(List.of());
    assertThatThrownBy(() -> service.execute(command, actor))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            failure -> assertThat(failure.fieldErrors()).containsKey("status"));
    assertThat(plan.status()).isEqualTo(SeasonPlanStatus.DRAFT);
    assertThat(plan.editVersion()).isEqualTo(command.editVersion());
    verify(plans, never()).save(any());
    verify(jdbc)
        .query(
            anyString(),
            org.mockito.ArgumentMatchers.<RowMapper<Receipt>>any(),
            eq(command.operationId()));
    verifyNoMoreInteractions(jdbc);
    verifyNoInteractions(source, policy, audit);
  }

  private Command command(Kind kind) {
    boolean stabilized =
        kind == Kind.RESUME || kind == Kind.RECOVER_TO_ACTIVE || kind == Kind.RECOVER_TO_CORRECTION;
    return new Command(
        UUID.randomUUID(),
        plan.id(),
        plan.editVersion(),
        kind,
        "original reason",
        stabilized ? UUID.randomUUID() : null);
  }

  private SeasonPlan createPlan() {
    var draft = SeasonPlanTestFixture.validPlanDraft("author");
    var created =
        SeasonPlan.createDraft(
            UUID.randomUUID(),
            draft.seasonType(),
            draft.targetTerritories(),
            draft.timeWindows(),
            draft.naturalPhenomenonParameters(),
            draft.targetClimateMetrics(),
            List.of(),
            "author",
            clock.instant());
    created.restoreEditVersion(UUID.randomUUID());
    return created;
  }
}
