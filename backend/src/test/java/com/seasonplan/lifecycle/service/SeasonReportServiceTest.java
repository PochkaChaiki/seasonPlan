package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.reporting.application.SeasonReportService;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SeasonReportServiceTest {
  private ExecutionTestFixture fixture;

  @BeforeEach
  void setUp() {
    fixture = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    fixture.successfulSources();
  }

  @Test
  void correctionCanCompleteInitially() {
    fixture.setStatus(SeasonPlanStatus.ACTIVE);
    var draft =
        fixture.completion.generate(
            fixture.plan.id(), "Correction", ActorRole.FAIRY_PLANNER, "planner");
    fixture.completion.approveAndComplete(
        fixture.plan.id(), draft.id(), ActorRole.CHIEF_GUARDIAN, "guardian");
    assertThat(fixture.plans.findById(fixture.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.COMPLETED);
  }

  @Test
  void guardianConfirmsImmutableReportBeforeCompletionAndArchival() {
    SeasonReport draft =
        fixture.completion.generate(fixture.plan.id(), "Итоги", ActorRole.FAIRY_PLANNER, "planner");
    assertThat(draft.blockers()).isEmpty();
    assertThat(fixture.plans.findById(fixture.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
    SeasonReport approved =
        fixture.completion.approveAndComplete(
            fixture.plan.id(), draft.id(), ActorRole.CHIEF_GUARDIAN, "guardian");
    assertThat(approved.status()).isEqualTo(SeasonReport.Status.APPROVED);
    assertThat(fixture.plans.findById(fixture.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.COMPLETED);
    assertThat(approved.snapshot().kpis().pollenVariance()).isEqualByComparingTo("-20.000");
    assertThat(
            fixture
                .completion
                .archive(fixture.plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian")
                .status())
        .isEqualTo(SeasonPlanStatus.ARCHIVED);
    assertThatThrownBy(
            () ->
                fixture.completion.generate(
                    fixture.plan.id(), "Изменение", ActorRole.FAIRY_PLANNER, "planner"))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(() -> approved.snapshot().metrics().clear())
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  void incompleteDataCreatesBlockedDraftAndCriticalIncidentPreventsCompletion() {
    fixture.sessions.clear();
    fixture.metrics.clear();
    SeasonReport draft =
        fixture.completion.generate(fixture.plan.id(), "Итоги", ActorRole.FAIRY_PLANNER, "planner");
    assertThat(draft.blockers()).contains("ritual-success", "climate-metrics");
    assertThatThrownBy(
            () ->
                fixture.completion.approveAndComplete(
                    fixture.plan.id(), draft.id(), ActorRole.CHIEF_GUARDIAN, "guardian"))
        .isInstanceOf(DomainValidationException.class);
    fixture.successfulSources();
    fixture.response.registerIncident(
        fixture.plan.id(),
        MagicIncident.Type.CLIMATE,
        "Причина",
        "Последствия",
        ActorRole.MAGIC_ANOMALY_CONTROLLER,
        "controller");
    SeasonReport blocked =
        fixture.completion.generate(fixture.plan.id(), "Итоги", ActorRole.FAIRY_PLANNER, "planner");
    assertThat(blocked.blockers()).contains("critical-incidents");
    assertThatThrownBy(
            () ->
                fixture.completion.approveAndComplete(
                    fixture.plan.id(), blocked.id(), ActorRole.CHIEF_GUARDIAN, "guardian"))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void criticalIncidentBlocksCompletionAgainAfterReopening() {
    // TC-10-8/9: regenerate after each change so stale data cannot explain a denial.
    var id = fixture.plan.id();
    var controller = ActorRole.MAGIC_ANOMALY_CONTROLLER;
    var incident =
        fixture.response.registerClassified(
            id,
            MagicIncident.Type.CLIMATE,
            MagicIncident.Severity.CRITICAL,
            "frost",
            "late bloom",
            controller,
            "controller");
    assertThat(fixture.events)
        .singleElement()
        .satisfies(
            event -> {
              assertThat(event.type()).isEqualTo("INCIDENT_REGISTERED");
              assertThat(event.recipients())
                  .containsExactlyInAnyOrder("CHIEF_GUARDIAN", "MAGIC_ANOMALY_CONTROLLER");
            });
    assertCompletionBlockedOnlyBy("critical-incidents");
    fixture.response.resolveIncident(incident.id(), controller, "controller");
    assertThat(fixture.response.hasCriticalCondition(id)).isFalse();
    var unblocked = fixture.completion.generate(id, "Clear", ActorRole.FAIRY_PLANNER, "planner");
    assertThat(unblocked.blockers()).isEmpty();
    fixture.response.reopenIncident(incident.id(), controller, "controller");
    assertThat(fixture.response.hasCriticalCondition(id)).isTrue();
    assertCompletionBlockedOnlyBy("critical-incidents");
    fixture.response.resolveIncident(incident.id(), controller, "controller");
    var latest = fixture.completion.generate(id, "Clear again", ActorRole.FAIRY_PLANNER, "planner");
    fixture.completion.approveAndComplete(id, latest.id(), ActorRole.CHIEF_GUARDIAN, "guardian");
    assertThat(fixture.plans.findById(id).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.COMPLETED);
  }

  @Test
  void onlyOneOpenCorrectionBlocksTheChiefEvenWhenAllTasksAreComplete() {
    // TC-12-7: no incident, failed ritual or unfinished task masks the correction.
    fixture.response.createAction(
        fixture.plan.id(),
        null,
        "Cool grove",
        "owner",
        fixture.now.plusSeconds(3600),
        ActorRole.CLIMATE_BALANCER,
        "balancer");
    assertThat(fixture.incidents).isEmpty();
    assertCompletionBlockedOnlyBy("completed-corrections");
  }

  private void assertCompletionBlockedOnlyBy(String reason) {
    var id = fixture.plan.id();
    var draft = fixture.completion.generate(id, "Blocked", ActorRole.FAIRY_PLANNER, "planner");
    assertThat(draft.blockers()).containsExactly(reason);
    var before = List.copyOf(fixture.audit.entriesFor(id));
    assertThatThrownBy(
            () ->
                fixture.completion.approveAndComplete(
                    id, draft.id(), ActorRole.CHIEF_GUARDIAN, "guardian"))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            error -> assertThat(error.fieldErrors()).containsEntry("completion", List.of(reason)));
    assertThat(fixture.approvedReport).isNull();
    assertThat(fixture.audit.entriesFor(id)).containsExactlyElementsOf(before);
    assertThat(fixture.plans.findById(id).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
  }

  @Test
  void missingExternalUsageRemainsReportBlocker() {
    fixture.pollenSummary = null;
    var draft =
        fixture.completion.generate(
            fixture.plan.id(), "Missing usage", ActorRole.FAIRY_PLANNER, "planner");
    assertThat(draft.snapshot().pollen()).isNull();
    assertThat(draft.blockers()).contains("pollen-totals");
  }

  @Test
  void pollenOutageDoesNotPersistReportOrAppendSuccessAudit() {
    var failure = new com.seasonplan.pollen.api.PollenTreeUnavailableException("offline");
    org.mockito.Mockito.when(fixture.pollenPort.summary(fixture.plan.id())).thenThrow(failure);
    assertThatThrownBy(
            () ->
                fixture.completion.generate(
                    fixture.plan.id(), "Offline", ActorRole.FAIRY_PLANNER, "planner"))
        .isSameAs(failure);
    assertThat(fixture.draftReport).isNull();
    assertThat(fixture.audit.entriesFor(fixture.plan.id())).isEmpty();
  }

  @Test
  void staleSourcesRequireRegenerationAndOldDraftCannotBeApproved() {
    SeasonReport first =
        fixture.completion.generate(
            fixture.plan.id(), "Первая версия", ActorRole.FAIRY_PLANNER, "planner");
    fixture.pollenSummary =
        new com.seasonplan.pollen.application.port.PollenTreeClient.Summary(
            fixture.pollenSummary.reservationId(),
            new BigDecimal("100"),
            new BigDecimal("90"),
            "v2");
    assertThatThrownBy(
            () ->
                fixture.completion.approveAndComplete(
                    fixture.plan.id(), first.id(), ActorRole.CHIEF_GUARDIAN, "guardian"))
        .isInstanceOf(DomainValidationException.class);
    SeasonReport second =
        fixture.completion.generate(
            fixture.plan.id(), "Вторая версия", ActorRole.FAIRY_PLANNER, "planner");
    assertThat(second.version()).isEqualTo(first.version() + 1);
    assertThatThrownBy(
            () ->
                fixture.completion.approveAndComplete(
                    fixture.plan.id(), first.id(), ActorRole.CHIEF_GUARDIAN, "guardian"))
        .isInstanceOf(DomainValidationException.class);
    assertThat(
            fixture
                .completion
                .approveAndComplete(
                    fixture.plan.id(), second.id(), ActorRole.CHIEF_GUARDIAN, "guardian")
                .title())
        .isEqualTo("Вторая версия");
  }

  @Test
  void unfinishedTasksAndActionsBlockCompletionAndExportRequiresApprovedSnapshot() {
    fixture.tasks.set(0, new SeasonReport.TaskResult(fixture.tasks.get(0).id(), "Work", false));
    fixture.response.createAction(
        fixture.plan.id(),
        null,
        "Исправить",
        "owner",
        fixture.now.plusSeconds(3600),
        ActorRole.CLIMATE_BALANCER,
        "balancer");
    SeasonReport draft =
        fixture.completion.generate(fixture.plan.id(), "Итоги", ActorRole.FAIRY_PLANNER, "planner");
    assertThat(draft.blockers()).contains("completed-tasks", "completed-corrections");
    assertThatThrownBy(
            () -> fixture.completion.export(fixture.plan.id(), SeasonReportService.Format.HTML))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () ->
                fixture.completion.approveAndComplete(
                    fixture.plan.id(), draft.id(), ActorRole.FAIRY_PLANNER, "planner"))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  @Test
  void revisedPresentationCreatesNewDraftWithoutChangingApprovedExport() {
    SeasonReport first =
        fixture.completion.generate(
            fixture.plan.id(), "Исходный отчёт", ActorRole.FAIRY_PLANNER, "planner");
    final SeasonReport approved =
        fixture.completion.approveAndComplete(
            fixture.plan.id(), first.id(), ActorRole.CHIEF_GUARDIAN, "guardian");
    SeasonReport revision =
        fixture.completion.generate(
            fixture.plan.id(), "Новый заголовок", ActorRole.FAIRY_PLANNER, "planner");
    assertThat(revision.version()).isEqualTo(2);
    assertThat(fixture.completion.view(fixture.plan.id()).orElseThrow()).isEqualTo(revision);
    fixture.completion.export(fixture.plan.id(), SeasonReportService.Format.HTML);
    assertThat(fixture.exported).isEqualTo(approved);
    SeasonReport revisedApproval =
        fixture.completion.approveAndComplete(
            fixture.plan.id(), revision.id(), ActorRole.CHIEF_GUARDIAN, "guardian");
    assertThat(revisedApproval.version()).isEqualTo(2);
    assertThat(approved.title()).isEqualTo("Исходный отчёт");
    assertThat(fixture.plans.findById(fixture.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.COMPLETED);
  }

  @Test
  void pendingReportRevisionMustBeApprovedBeforeArchival() {
    SeasonReport first =
        fixture.completion.generate(
            fixture.plan.id(), "Исходный отчёт", ActorRole.FAIRY_PLANNER, "planner");
    fixture.completion.approveAndComplete(
        fixture.plan.id(), first.id(), ActorRole.CHIEF_GUARDIAN, "guardian");
    fixture.completion.generate(fixture.plan.id(), "Уточнение", ActorRole.FAIRY_PLANNER, "planner");
    assertThatThrownBy(
            () ->
                fixture.completion.archive(fixture.plan.id(), ActorRole.CHIEF_GUARDIAN, "guardian"))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void reportKpisAndHistoricalComparisonUseCapturedDataAndCatalogVersion() {
    SeasonReport first =
        fixture.completion.generate(fixture.plan.id(), "Итоги", ActorRole.FAIRY_PLANNER, "planner");
    var kpis = first.snapshot().kpis();
    assertThat(kpis.consumptionRatio()).isEqualByComparingTo("0.8000");
    assertThat(kpis.meanDeviation()).isEqualByComparingTo("0.0000");
    assertThat(kpis.ritualSuccessRate()).isEqualByComparingTo("1.0000");
    assertThat(kpis.criticalDeviationCount()).isZero();
    assertThat(kpis.incidentCounts()).containsEntry(MagicIncident.Severity.CRITICAL, 0L);
    for (int year : List.of(2022, 2023, 2025, 2026)) {
      var approvedAt = java.time.Instant.parse(year + "-01-01T00:00:00Z");
      fixture.approvedReports.add(
          new SeasonReport(
              UUID.randomUUID(),
              fixture.plan.id(),
              1,
              "История",
              first.snapshot(),
              List.of(),
              SeasonReport.Status.APPROVED,
              "planner",
              approvedAt,
              "guardian",
              approvedAt));
    }
    assertThat(fixture.completion.historicalComparison(fixture.plan.id()))
        .extracting(report -> report.approvedAt().toString())
        .containsExactly("2023-01-01T00:00:00Z", "2025-01-01T00:00:00Z");
    var old = first.snapshot();
    var differentCatalog =
        new SeasonReport.Snapshot(
            old.seasonType(),
            "v2",
            old.territories(),
            old.phenomena(),
            old.targets(),
            old.tasks(),
            old.metrics(),
            old.incidents(),
            old.actions(),
            old.rituals(),
            old.pollen());
    fixture.approvedReports.add(
        new SeasonReport(
            UUID.randomUUID(),
            fixture.plan.id(),
            1,
            "Другой каталог",
            differentCatalog,
            List.of(),
            SeasonReport.Status.APPROVED,
            "planner",
            fixture.now.minusSeconds(31536000),
            "guardian",
            fixture.now.minusSeconds(31536000)));
    assertThat(fixture.completion.historicalComparison(fixture.plan.id())).hasSize(2);
  }

  @Test
  void exportsUseOnlyApprovedVersionAndCannotMutateSnapshot() {
    SeasonReport draft =
        fixture.completion.generate(fixture.plan.id(), "Итоги", ActorRole.FAIRY_PLANNER, "planner");
    fixture.completion.approveAndComplete(
        fixture.plan.id(), draft.id(), ActorRole.CHIEF_GUARDIAN, "guardian");
    var export = fixture.completion.export(fixture.plan.id(), SeasonReportService.Format.PDF);
    assertThat(export.filename()).endsWith("-v1.pdf");
    assertThat(fixture.exported.status()).isEqualTo(SeasonReport.Status.APPROVED);
  }
}
