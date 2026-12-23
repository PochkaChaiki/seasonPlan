package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.domain.SeasonPlanStatus;
import org.junit.jupiter.api.Test;

class CriticalConditionTest {
  @Test
  void firstOpenLastClearAndReopenAreAuditedWithoutChangingPhase() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    var first =
        f.response.registerClassified(
            f.plan.id(),
            MagicIncident.Type.CLIMATE,
            MagicIncident.Severity.CRITICAL,
            "first",
            "effect",
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    var second =
        f.response.registerClassified(
            f.plan.id(),
            MagicIncident.Type.CLIMATE,
            MagicIncident.Severity.CRITICAL,
            "second",
            "effect",
            ActorRole.MAGIC_ANOMALY_CONTROLLER,
            "controller");
    f.response.resolveIncident(first.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller");
    assertThat(f.response.hasCriticalCondition(f.plan.id())).isTrue();
    f.response.resolveIncident(second.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller");
    assertThat(f.response.hasCriticalCondition(f.plan.id())).isFalse();
    f.response.reopenIncident(first.id(), ActorRole.MAGIC_ANOMALY_CONTROLLER, "controller");
    assertThat(f.response.hasCriticalCondition(f.plan.id())).isTrue();
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
    assertThat(
            f.audit.entriesFor(f.plan.id()).stream()
                .filter(e -> e.action() == AuditAction.SEASON_OPERATIONAL_DECISION)
                .map(e -> e.comment())
                .toList())
        .containsExactly(
            "CRITICAL condition opened", "CRITICAL condition cleared", "CRITICAL condition opened");
  }

  @Test
  void highDoesNotActivateCriticalCondition() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    f.response.registerClassified(
        f.plan.id(),
        MagicIncident.Type.CLIMATE,
        MagicIncident.Severity.HIGH,
        "cause",
        "effect",
        ActorRole.MAGIC_ANOMALY_CONTROLLER,
        "controller");
    assertThat(f.response.hasCriticalCondition(f.plan.id())).isFalse();
    assertThat(f.events)
        .singleElement()
        .satisfies(
            event -> {
              assertThat(event.type()).isEqualTo("INCIDENT_REGISTERED");
              assertThat(event.recipients())
                  .containsExactlyInAnyOrder("CHIEF_GUARDIAN", "MAGIC_ANOMALY_CONTROLLER");
            });
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
  }
}
