package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.monitoring.application.MonitoringService;
import com.seasonplan.response.application.IncidentResponseService;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class EmergencyTransitionTest {
  @Test
  void runningRitualCanRecordDiagnosticsButNotSucceedWithCriticalIncident() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.RITUAL_READY);
    var session = f.rituals.start(f.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator");
    f.response.registerIncident(
        f.plan.id(),
        MagicIncident.Type.RITUAL,
        "cause",
        "effect",
        ActorRole.MAGIC_ANOMALY_CONTROLLER,
        "controller");
    f.rituals.recordEvent(
        session.id(),
        "EMERGENCY_DIAGNOSTIC",
        "stopped safely",
        ActorRole.TALENT_COORDINATOR,
        "coordinator");
    var failed =
        f.rituals.finish(session.id(), null, null, ActorRole.TALENT_COORDINATOR, "coordinator");
    assertThat(failed.result()).isEqualTo(com.seasonplan.ritual.domain.RitualSession.Result.FAILED);
    assertThat(failed.events())
        .extracting(com.seasonplan.ritual.domain.RitualSession.Event::type)
        .contains("EMERGENCY_DIAGNOSTIC");
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.RITUAL_READY);
    assertThat(f.audit.entriesFor(f.plan.id()))
        .extracting(com.seasonplan.audit.api.AuditLogEntry::action)
        .contains(
            com.seasonplan.audit.api.AuditAction.RITUAL_EVENT_RECORDED,
            com.seasonplan.audit.api.AuditAction.RITUAL_SESSION_FINISHED)
        .doesNotContain(com.seasonplan.audit.api.AuditAction.SEASON_PLAN_ACTIVATED);
  }

  @Test
  void criticalRegistrationPreservesPhaseAndMitigationRemainsAvailable() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    var incident =
        f.response.registerIncident(
            f.plan.id(),
            MagicIncident.Type.CLIMATE,
            "cause",
            "effect",
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status().name()).isEqualTo("ACTIVE");
    var action =
        f.response.createAction(
            f.plan.id(),
            incident.id(),
            "stabilize",
            "controller",
            f.now.plusSeconds(60),
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    f.response.changeAction(
        action.id(),
        CorrectionAction.Status.IN_PROGRESS,
        null,
        ActorRole.MAGIC_ANOMALY_CONTROLLER,
        "controller");
    f.response.changeAction(
        action.id(),
        CorrectionAction.Status.DONE,
        null,
        ActorRole.MAGIC_ANOMALY_CONTROLLER,
        "controller");
    f.response.resolveIncident(incident.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller");
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status().name()).isEqualTo("ACTIVE");
    assertThat(f.audit.entriesFor(f.plan.id()))
        .extracting(entry -> entry.action().name())
        .contains("SEASON_OPERATIONAL_DECISION");
  }

  @Test
  void criticalMetricBatchPreservesPhaseAndContinuesDiagnosticsAndReplay() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    var critical =
        new MonitoringService.Measurement(
            "sensor", "critical", "temperature", "CELSIUS", new BigDecimal("24"), f.now);
    var normal =
        new MonitoringService.Measurement(
            "sensor", "normal", "temperature", "CELSIUS", new BigDecimal("20"), f.now);
    assertThat(
            f.monitoring.importMetrics(
                f.plan.id(), List.of(critical, normal), ActorRole.CLIMATE_BALANCER, "balancer"))
        .hasSize(2);
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status().name()).isEqualTo("ACTIVE");
    f.monitoring.record(f.plan.id(), critical, ActorRole.CLIMATE_BALANCER, "balancer");
    assertThat(f.incidents).hasSize(1);
    assertThat(
            f.audit.entriesFor(f.plan.id()).stream()
                .filter(entry -> entry.action().name().equals("SEASON_OPERATIONAL_DECISION")))
        .hasSize(1);
  }

  @Test
  void escalationAndReopeningUpdateCriticalCondition() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    var highRules =
        new IncidentResponseService(
            new com.seasonplan.season.application.SeasonQueryService(f.plans),
            new com.seasonplan.season.application.SeasonLifecycleService(
                f.plans, f.transactions, f.audit, f.clock),
            f.incidentPort,
            f.correctionPort,
            type -> MagicIncident.Severity.HIGH,
            f.transactions,
            f.outbox,
            f.audit,
            f.clock);
    var incident =
        highRules.registerIncident(
            f.plan.id(),
            MagicIncident.Type.CLIMATE,
            "cause",
            "effect",
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
    highRules.overrideSeverity(
        incident.id(),
        MagicIncident.Severity.CRITICAL,
        "confirmed",
        ActorRole.CHIEF_GUARDIAN,
        "chief");
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status().name()).isEqualTo("ACTIVE");
    highRules.resolveIncident(incident.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller");
    // Reopening reactivates the condition without changing phase.
    f.setStatus(SeasonPlanStatus.ACTIVE);
    highRules.reopenIncident(incident.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller");
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status().name()).isEqualTo("ACTIVE");
  }

  @Test
  void severityReductionClearsCriticalConditionAndAllowsRitual() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.RITUAL_READY);
    var incident =
        f.response.registerIncident(
            f.plan.id(),
            MagicIncident.Type.RITUAL,
            "cause",
            "effect",
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status().name())
        .isEqualTo("RITUAL_READY");
    f.response.overrideSeverity(
        incident.id(),
        MagicIncident.Severity.HIGH,
        "reassessed",
        ActorRole.CHIEF_GUARDIAN,
        "chief");
    assertThat(f.rituals.start(f.plan.id(), ActorRole.TALENT_COORDINATOR, "coordinator"))
        .isNotNull();
  }
}
