package com.seasonplan.lifecycle.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.monitoring.domain.ClimateMetric;
import com.seasonplan.pollen.domain.PollenUsage;
import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.reporting.domain.ReportPolicy;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.ritual.domain.RitualSession;
import com.seasonplan.season.domain.SeasonPlan;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReportDomainTest {
  @Test
  @org.junit.jupiter.api.DisplayName("TC-15-3: Changing one measurement invalidates the draft")
  void changingOneMeasurementInvalidatesAnOtherwiseApprovableDraft() {
    UUID plan = UUID.randomUUID();
    UUID reading = UUID.randomUUID();
    var original = snapshot(plan, reading, 20);
    var draft =
        new SeasonReport(
            UUID.randomUUID(),
            plan,
            1,
            "Итоги",
            original,
            List.of(),
            SeasonReport.Status.DRAFT,
            "planner",
            Instant.EPOCH,
            null,
            null);
    ReportPolicy.requireApprovableSnapshot(snapshot(plan, reading, 20), draft);

    var changed = snapshot(plan, reading, 21);
    assertThat(changed.blockers()).isEmpty();
    assertThatThrownBy(() -> ReportPolicy.requireApprovableSnapshot(changed, draft))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            error -> assertThat(error.fieldErrors()).containsOnlyKeys("report"));
  }

  private SeasonReport.Snapshot snapshot(UUID plan, UUID reading, int value) {
    var ritual =
        RitualSession.start(
                new UUID(0, 1),
                plan,
                1,
                "coordinator",
                Instant.EPOCH,
                List.of(new RitualSession.Participant("fairy", "LEAD", Instant.EPOCH)))
            .succeed(Instant.EPOCH);
    var metric =
        new ClimateMetric(
            reading,
            plan,
            "sensor",
            "reading",
            MetricDefinition.TEMPERATURE,
            BigDecimal.valueOf(value),
            BigDecimal.valueOf(20),
            BigDecimal.ONE,
            null,
            Instant.EPOCH);
    return new SeasonReport.Snapshot(
        "SPRING",
        "v1",
        List.of("north"),
        Map.of(),
        Map.of("temperature", 20.0),
        List.of(new SeasonReport.TaskResult(new UUID(0, 2), "Water", true)),
        List.of(metric),
        List.of(),
        List.of(),
        List.of(ritual),
        new PollenUsage(new UUID(0, 3), BigDecimal.TEN, BigDecimal.ONE, "v1"),
        1L);
  }

  @Test
  void approvalCannotBeForgedByOmittingBlockersFromAnIncompleteSnapshot() {
    var snapshot =
        new SeasonReport.Snapshot(
            "SPRING",
            "v1",
            List.of("north"),
            Map.of(),
            Map.of("temperature", 20.0),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null);
    assertThatThrownBy(
            () ->
                new SeasonReport(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    1,
                    "Итоги",
                    snapshot,
                    List.of(),
                    SeasonReport.Status.APPROVED,
                    "planner",
                    Instant.EPOCH,
                    "guardian",
                    Instant.EPOCH))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void activationRequiresSuccessfulSessionForTheSamePlan() {
    SeasonPlan plan =
        SeasonPlan.rehydrate(
            UUID.randomUUID(),
            "SPRING",
            List.of(),
            List.of(),
            Map.of(),
            Map.of(),
            SeasonPlanStatus.RITUAL_READY,
            null,
            List.of(),
            "planner",
            "planner",
            Instant.EPOCH,
            Instant.EPOCH,
            new com.seasonplan.season.domain.MaterialRevisionStamp(
                0,
                "system:migration",
                java.time.Instant.EPOCH,
                com.seasonplan.season.domain.MaterialRevisionStamp.Reason.LEGACY_BASELINE));
    RitualSession other =
        RitualSession.start(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "coordinator",
                Instant.EPOCH,
                List.of(new RitualSession.Participant("fairy", "LEAD", Instant.EPOCH)))
            .succeed(Instant.EPOCH);
    assertThatThrownBy(
            () ->
                plan.activate(
                    new com.seasonplan.season.api.SeasonLifecycle.RitualEvidence(
                        other.id(),
                        other.seasonPlanId(),
                        other.result() == RitualSession.Result.SUCCESS),
                    "coordinator",
                    Instant.EPOCH))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(plan.status()).isEqualTo(SeasonPlanStatus.RITUAL_READY);
  }
}
