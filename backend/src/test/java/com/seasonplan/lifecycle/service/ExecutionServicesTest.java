package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditLogEntry;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.monitoring.application.MonitoringService;
import com.seasonplan.monitoring.domain.ClimateMetric;
import com.seasonplan.response.application.IncidentResponseService;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.ritual.domain.RitualSession;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ExecutionServicesTest {
  private ExecutionTestFixture fixture;

  @BeforeEach
  void setUp() {
    fixture = new ExecutionTestFixture(SeasonPlanStatus.RITUAL_READY);
  }

  @Test
  void successfulRitualSnapshotsParticipantsAndActivatesOnlyAfterCompletion() {
    RitualSession session =
        fixture.rituals.start(fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThat(fixture.plan.status()).isEqualTo(SeasonPlanStatus.RITUAL_READY);
    assertThat(session.participants()).hasSize(1);
    fixture.rituals.recordEvent(
        session.id(), "LAUNCH_VALIDATED", "ok", ActorRole.TALENT_COORDINATOR, "coordinator");
    RitualSession completed =
        fixture.rituals.finish(
            session.id(), null, null, ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThat(completed.result()).isEqualTo(RitualSession.Result.SUCCESS);
    assertThat(fixture.plans.findById(fixture.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
    assertThatThrownBy(
            () ->
                fixture.rituals.start(
                    fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(fixture.audit.entriesFor(fixture.plan.id()))
        .extracting(AuditLogEntry::action)
        .contains(AuditAction.RITUAL_SESSION_STARTED, AuditAction.SEASON_PLAN_ACTIVATED);
  }

  @Test
  void onlyOneAttemptMayRunAndFailedAttemptCanBeRetried() {
    RitualSession first =
        fixture.rituals.start(fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThatThrownBy(
            () ->
                fixture.rituals.start(
                    fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOf(DomainValidationException.class);
    RitualSession failed =
        fixture.rituals.finish(
            first.id(),
            "START_FAILURE",
            "Ритуал не выполнен",
            ActorRole.TALENT_COORDINATOR,
            "coordinator");
    assertThat(failed.result()).isEqualTo(RitualSession.Result.FAILED);
    assertThat(failed.failureCode()).isEqualTo("START_FAILURE");
    assertThat(
            fixture
                .rituals
                .start(fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator")
                .attempt())
        .isEqualTo(2);
  }

  @Test
  void readinessIsRecheckedAtCompletionAndMissingEventsAreNotSuccess() {
    RitualSession first =
        fixture.rituals.start(fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThat(
            fixture
                .rituals
                .finish(first.id(), null, null, ActorRole.TALENT_COORDINATOR, "coordinator")
                .result())
        .isEqualTo(RitualSession.Result.FAILED);
    RitualSession second =
        fixture.rituals.start(fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    fixture.rituals.recordEvent(
        second.id(), "LAUNCH_VALIDATED", "ok", ActorRole.TALENT_COORDINATOR, "coordinator");
    fixture.readinessBlockers = List.of("pollen-confirmed");
    assertThat(
            fixture
                .rituals
                .finish(second.id(), null, null, ActorRole.TALENT_COORDINATOR, "coordinator")
                .result())
        .isEqualTo(RitualSession.Result.FAILED);
    assertThat(fixture.plans.findById(fixture.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.RITUAL_READY);
  }

  @Test
  void participantConfirmationIsComparedAtDatabaseMicrosecondPrecision() {
    fixture.participants =
        List.of(
            new RitualSession.Participant(
                "fairy", "RITUAL_LEAD", Instant.parse("2026-03-01T10:00:00.123456789Z")));
    RitualSession session =
        fixture.rituals.start(fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    fixture.participants =
        List.of(
            new RitualSession.Participant(
                "fairy", "RITUAL_LEAD", Instant.parse("2026-03-01T10:00:00.123456Z")));
    fixture.rituals.recordEvent(
        session.id(), "LAUNCH_VALIDATED", "ok", ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThat(
            fixture
                .rituals
                .finish(session.id(), null, null, ActorRole.TALENT_COORDINATOR, "coordinator")
                .result())
        .isEqualTo(RitualSession.Result.SUCCESS);
  }

  @Test
  void metricReplayAcceptsPostgresMicrosecondTimestamp() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    Instant input = Instant.parse("2026-03-01T10:00:00.123456789Z");
    var measurement =
        new MonitoringService.Measurement(
            "sensor", "precise", "temperature", "CELSIUS", new BigDecimal("20.00"), input);
    ClimateMetric first =
        fixture.monitoring.record(
            fixture.plan.id(), measurement, ActorRole.CLIMATE_BALANCER, "balancer");
    fixture.metrics.put(
        first.id(),
        new ClimateMetric(
            first.id(),
            first.seasonPlanId(),
            first.source(),
            first.sourceEventId(),
            first.definition(),
            first.value(),
            first.target(),
            first.tolerance(),
            null,
            Instant.parse("2026-03-01T10:00:00.123456Z")));
    assertThat(
            fixture
                .monitoring
                .record(fixture.plan.id(), measurement, ActorRole.CLIMATE_BALANCER, "balancer")
                .id())
        .isEqualTo(first.id());
  }

  @Test
  void participantRevocationBetweenStartAndFinishPreventsActivation() {
    RitualSession session =
        fixture.rituals.start(fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    fixture.rituals.recordEvent(
        session.id(), "LAUNCH_VALIDATED", "ok", ActorRole.TALENT_COORDINATOR, "coordinator");
    fixture.participants =
        List.of(new RitualSession.Participant("replacement", "RITUAL_LEAD", fixture.now));
    assertThat(
            fixture
                .rituals
                .finish(session.id(), null, null, ActorRole.TALENT_COORDINATOR, "coordinator")
                .result())
        .isEqualTo(RitualSession.Result.FAILED);
  }

  @Test
  void failureMessageWithoutFailureCodeIsNotTreatedAsSuccess() {
    RitualSession session =
        fixture.rituals.start(fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    fixture.rituals.recordEvent(
        session.id(), "LAUNCH_VALIDATED", "ok", ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThatThrownBy(
            () ->
                fixture.rituals.finish(
                    session.id(), null, "Ошибка", ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void criticalMetricImportIsIdempotentAndCreatesIncidentActionAndNotification() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    MonitoringService.Measurement measurement =
        new MonitoringService.Measurement(
            "sensor", "event-1", "temperature", "CELSIUS", new BigDecimal("24"), fixture.now);
    ClimateMetric metric =
        fixture.monitoring.record(
            fixture.plan.id(), measurement, ActorRole.CLIMATE_BALANCER, "balancer");
    assertThat(metric.deviationScore()).isEqualByComparingTo("2.0000");
    assertThat(
            fixture
                .monitoring
                .record(fixture.plan.id(), measurement, ActorRole.CLIMATE_BALANCER, "balancer")
                .id())
        .isEqualTo(metric.id());
    assertThat(fixture.metrics).hasSize(1);
    assertThat(fixture.incidents).hasSize(1);
    assertThat(fixture.actions).hasSize(1);
    assertThat(fixture.events).hasSize(1);
    assertThat(fixture.response.hasCriticalCondition(fixture.plan.id())).isTrue();
    assertThat(fixture.plans.findById(fixture.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
  }

  @Test
  void boundaryDeviationCreatesActionWithoutCriticalOperatingCondition() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    ClimateMetric metric =
        fixture.monitoring.record(
            fixture.plan.id(),
            new MonitoringService.Measurement(
                "manual",
                UUID.randomUUID().toString(),
                "temperature",
                "CELSIUS",
                new BigDecimal("22"),
                fixture.now),
            ActorRole.CLIMATE_BALANCER,
            "balancer");
    assertThat(metric.deviationScore()).isEqualByComparingTo("1.0000");
    assertThat(fixture.actions).hasSize(1);
    assertThat(fixture.incidents).isEmpty();
    assertThat(fixture.events)
        .extracting(com.seasonplan.notification.api.NotificationOutbox.Event::type)
        .contains("CORRECTION_ASSIGNED");
  }

  @Test
  void criticalNotificationsDeduplicateRecipientsWhenOwnerIsAlsoGuardian() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    var monitoring =
        new MonitoringService(
            new com.seasonplan.season.application.SeasonQueryService(fixture.plans),
            fixture.metricPort,
            (id, metric) ->
                new com.seasonplan.monitoring.application.port.MetricRuleProvider.MetricRule(
                    new BigDecimal("20"),
                    new BigDecimal("2"),
                    "v1",
                    "CHIEF_GUARDIAN",
                    java.time.Duration.ofHours(1)),
            fixture.metricReactions,
            fixture.transactions,
            fixture.audit,
            fixture.clock);
    monitoring.record(
        fixture.plan.id(),
        new MonitoringService.Measurement(
            "sensor", "owner-event", "temperature", "CELSIUS", new BigDecimal("24"), fixture.now),
        ActorRole.CLIMATE_BALANCER,
        "balancer");
    assertThat(fixture.events.get(0).recipients())
        .containsExactlyInAnyOrder("CHIEF_GUARDIAN", "MAGIC_ANOMALY_CONTROLLER");
  }

  @Test
  void everyResolvedThenReopenedIncidentProducesNewNotification() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    MagicIncident incident =
        fixture.response.registerIncident(
            fixture.plan.id(),
            MagicIncident.Type.SECURITY,
            "Причина",
            "Последствия",
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    for (int i = 0; i < 2; i++) {
      fixture.response.resolveIncident(
          incident.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller");
      fixture.response.reopenIncident(
          incident.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller");
    }
    assertThat(fixture.events).hasSize(3);
  }

  @Test
  void invalidMetricAndUnauthorizedCommandsHaveNoSideEffects() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    assertThatThrownBy(
            () ->
                fixture.monitoring.record(
                    fixture.plan.id(),
                    new MonitoringService.Measurement(
                        "sensor", "bad", "temperature", "PERCENT", BigDecimal.ONE, fixture.now),
                    ActorRole.CLIMATE_BALANCER,
                    "balancer"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(fixture.metrics).isEmpty();
    assertThatThrownBy(
            () -> fixture.rituals.start(fixture.plan.id(), ActorRole.FAIRY_PLANNER, "planner"))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  @Test
  void distinctCompositeImportKeysCannotCollideInCorrectionDeduplication() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    fixture.monitoring.record(
        fixture.plan.id(),
        new MonitoringService.Measurement(
            "a:b", "c", "temperature", "CELSIUS", new BigDecimal("22"), fixture.now),
        ActorRole.CLIMATE_BALANCER,
        "balancer");
    fixture.monitoring.record(
        fixture.plan.id(),
        new MonitoringService.Measurement(
            "a", "b:c", "temperature", "CELSIUS", new BigDecimal("22"), fixture.now),
        ActorRole.CLIMATE_BALANCER,
        "balancer");
    assertThat(fixture.metrics).hasSize(2);
    assertThat(fixture.actions).hasSize(2);
  }

  @Test
  void importedHistoryIsOrderedAndReusedKeysCannotChangeData() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    var newer =
        new MonitoringService.Measurement(
            "sensor", "newer", "temperature", "CELSIUS", new BigDecimal("20"), fixture.now);
    var older =
        new MonitoringService.Measurement(
            "sensor",
            "older",
            "temperature",
            "CELSIUS",
            new BigDecimal("20"),
            fixture.now.minusSeconds(60));
    fixture.monitoring.importMetrics(
        fixture.plan.id(), List.of(newer, older), ActorRole.CLIMATE_BALANCER, "balancer");
    assertThat(fixture.monitoring.history(fixture.plan.id()))
        .extracting(ClimateMetric::sourceEventId)
        .containsExactly("older", "newer");
    var changed =
        new MonitoringService.Measurement(
            "sensor", "newer", "temperature", "CELSIUS", new BigDecimal("21"), fixture.now);
    assertThatThrownBy(
            () ->
                fixture.monitoring.record(
                    fixture.plan.id(), changed, ActorRole.CLIMATE_BALANCER, "balancer"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(fixture.metrics).hasSize(2);
  }

  @Test
  void criticalIncidentBlocksLaunchAndSeverityOverrideRequiresGuardianAndReason() {
    MagicIncident incident =
        fixture.response.registerIncident(
            fixture.plan.id(),
            MagicIncident.Type.CLIMATE,
            "Причина",
            "Последствия",
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    assertThatThrownBy(
            () ->
                fixture.rituals.start(
                    fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(fixture.sessions).isEmpty();
    assertThatThrownBy(
            () ->
                fixture.response.overrideSeverity(
                    incident.id(),
                    MagicIncident.Severity.LOW,
                    " ",
                    ActorRole.CHIEF_GUARDIAN,
                    "guardian"))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () ->
                fixture.response.overrideSeverity(
                    incident.id(),
                    MagicIncident.Severity.LOW,
                    "Проверено",
                    ActorRole.MAGIC_ANOMALY_CONTROLLER,
                    "controller"))
        .isInstanceOf(AccessDeniedForRoleException.class);
    fixture.response.overrideSeverity(
        incident.id(),
        MagicIncident.Severity.HIGH,
        "Проверено",
        ActorRole.CHIEF_GUARDIAN,
        "guardian");
    assertThat(fixture.response.hasCriticalCondition(fixture.plan.id())).isFalse();
    assertThat(
            fixture.rituals.start(fixture.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isNotNull();
  }

  @Test
  void incidentResolutionClearsCriticalConditionAndOverdueEscalationIsDeduplicated() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    MagicIncident incident =
        fixture.response.registerIncident(
            fixture.plan.id(),
            MagicIncident.Type.CLIMATE,
            "Причина",
            "Последствия",
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    final CorrectionAction action =
        fixture.response.createAction(
            fixture.plan.id(),
            incident.id(),
            "Устранить",
            "owner",
            fixture.now.minusSeconds(1),
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    fixture.response.escalateOverdue();
    fixture.response.escalateOverdue();
    assertThat(fixture.events.stream().filter(event -> event.type().equals("CORRECTION_OVERDUE")))
        .hasSize(1);
    var nextDay =
        new IncidentResponseService(
            new com.seasonplan.season.application.SeasonQueryService(fixture.plans),
            new com.seasonplan.season.application.SeasonLifecycleService(
                fixture.plans, fixture.transactions, fixture.audit, fixture.clock),
            fixture.incidentPort,
            fixture.correctionPort,
            type -> MagicIncident.Severity.CRITICAL,
            fixture.transactions,
            fixture.outbox,
            fixture.audit,
            java.time.Clock.offset(fixture.clock, java.time.Duration.ofDays(1)));
    nextDay.escalateOverdue();
    assertThat(fixture.events.stream().filter(event -> event.type().equals("CORRECTION_OVERDUE")))
        .hasSize(2);
    assertThatThrownBy(
            () ->
                fixture.response.resolveIncident(
                    incident.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller"))
        .isInstanceOf(DomainValidationException.class);
    fixture.response.changeAction(
        action.id(),
        CorrectionAction.Status.IN_PROGRESS,
        null,
        ActorRole.MAGIC_ANOMALY_CONTROLLER,
        "controller");
    fixture.response.changeAction(
        action.id(),
        CorrectionAction.Status.DONE,
        null,
        ActorRole.MAGIC_ANOMALY_CONTROLLER,
        "controller");
    fixture.response.resolveIncident(
        incident.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller");
    assertThat(fixture.response.hasCriticalCondition(fixture.plan.id())).isFalse();
  }
}
