package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.adapter.out.export.SnapshotReportExporter;
import com.seasonplan.reporting.api.SeasonReporting;
import com.seasonplan.reporting.application.SeasonReportingService;
import com.seasonplan.reporting.application.UnavailableReportPolicies;
import com.seasonplan.reporting.application.port.SeasonReportRepository;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReportingDeliveryTest {
  @Test
  void publicOwnerDeniesUnconfiguredApprovalAndPreservesDraft() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    f.successfulSources();
    var policies = new UnavailableReportPolicies();
    var api =
        new com.seasonplan.reporting.application.SeasonReportingService(
            f.completion,
            f.reportPort,
            new com.seasonplan.season.application.SeasonQueryService(f.plans),
            f.transactions,
            f.audit,
            f.clock,
            policies,
            policies,
            policies,
            new SnapshotReportExporter());
    var planner =
        new com.seasonplan.identity.api.CurrentActor(
            java.util.UUID.randomUUID(),
            "planner",
            java.util.Set.of(com.seasonplan.identity.api.ActorRole.FAIRY_PLANNER));
    var guardian =
        new com.seasonplan.identity.api.CurrentActor(
            java.util.UUID.randomUUID(),
            "guardian",
            java.util.Set.of(com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN));
    var draft = api.generate(f.plan.id(), "Initial correction", planner);
    assertThatThrownBy(() -> api.approve(f.plan.id(), draft.id(), guardian))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("policy");
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ACTIVE);
  }

  @Test
  void reportReadUsesAccountUuidWhenCreatorIsAnAccount() {
    var fixture = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    UUID owner = UUID.randomUUID();
    var api = reportReads(fixture, owner.toString());
    assertThat(
            api.history(
                fixture.plan.id(),
                new CurrentActor(owner, "named-planner", Set.of(ActorRole.FAIRY_PLANNER))))
        .isEmpty();
  }

  @Test
  void reportReadDoesNotTreatAnAccountUuidAsAnotherUsersUsername() {
    var fixture = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    UUID owner = UUID.randomUUID();
    var api = reportReads(fixture, owner.toString());
    var other =
        new CurrentActor(UUID.randomUUID(), owner.toString(), Set.of(ActorRole.FAIRY_PLANNER));
    assertThatThrownBy(() -> api.history(fixture.plan.id(), other))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  @Test
  void reportReadRetainsLegacyUsernameAndRoleChecks() {
    var fixture = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    var api = reportReads(fixture, "legacy-planner");
    UUID actorId = UUID.randomUUID();
    var owner = new CurrentActor(actorId, "legacy-planner", Set.of(ActorRole.FAIRY_PLANNER));
    var nonOwner = new CurrentActor(actorId, "other-planner", Set.of(ActorRole.FAIRY_PLANNER));
    var chief = new CurrentActor(actorId, "chief", Set.of(ActorRole.CHIEF_GUARDIAN));
    var otherRole =
        new CurrentActor(actorId, "legacy-planner", Set.of(ActorRole.TALENT_COORDINATOR));
    assertThat(api.history(fixture.plan.id(), owner)).isEmpty();
    assertThat(api.history(fixture.plan.id(), chief)).isEmpty();
    assertThatThrownBy(() -> api.history(fixture.plan.id(), nonOwner))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> api.history(fixture.plan.id(), otherRole))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  @Test
  void presentationDoesNotTreatAnotherAccountsUsernameAsOwnershipOrPermitAnUnrelatedRole() {
    var fixture = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    UUID ownerId = UUID.randomUUID();
    var api = reportReads(fixture, ownerId.toString());
    var otherPlanner =
        new CurrentActor(UUID.randomUUID(), ownerId.toString(), Set.of(ActorRole.FAIRY_PLANNER));
    var otherRole =
        new CurrentActor(ownerId, ownerId.toString(), Set.of(ActorRole.TALENT_COORDINATOR));
    var command = new SeasonReporting.Presentation(UUID.randomUUID(), "Presentation title");
    assertThatThrownBy(() -> api.present(fixture.plan.id(), command, otherPlanner))
        .isInstanceOf(AccessDeniedForRoleException.class);
    assertThatThrownBy(() -> api.present(fixture.plan.id(), command, otherRole))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  private SeasonReporting reportReads(ExecutionTestFixture fixture, String creator) {
    var plan = mock(SeasonFacts.class);
    when(plan.createdBy()).thenReturn(creator);
    var seasons = mock(SeasonQueries.class);
    when(seasons.get(fixture.plan.id())).thenReturn(plan);
    var reports = mock(SeasonReportRepository.class);
    when(reports.history(fixture.plan.id())).thenReturn(List.of());
    var policies = new UnavailableReportPolicies();
    return new SeasonReportingService(
        fixture.completion,
        reports,
        seasons,
        fixture.transactions,
        fixture.audit,
        fixture.clock,
        policies,
        policies,
        policies,
        new SnapshotReportExporter());
  }

  @Test
  void approvalSourceIncludesMaterialRevision() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    f.successfulSources();
    var plan = new com.seasonplan.season.application.SeasonQueryService(f.plans).get(f.plan.id());
    var next =
        new com.seasonplan.season.api.SeasonFacts(
            plan.id(),
            plan.seasonType(),
            plan.targetTerritories(),
            plan.timeWindows(),
            plan.naturalPhenomenonParameters(),
            plan.targetClimateMetrics(),
            plan.status(),
            plan.approvalComment(),
            plan.readinessChecklist(),
            plan.createdBy(),
            plan.updatedBy(),
            plan.createdAt(),
            plan.updatedAt(),
            plan.approvalConditions(),
            plan.executionRules(),
            plan.materialRevision() + 1,
            plan.editVersion(),
            plan.schedule());
    var first =
        com.seasonplan.reporting.domain.ReportPolicy.snapshot(
            plan,
            "v1",
            java.util.List.of(),
            java.util.List.of(),
            java.util.List.of(),
            java.util.List.of(),
            java.util.List.of(),
            null);
    var changed =
        com.seasonplan.reporting.domain.ReportPolicy.snapshot(
            next,
            "v1",
            java.util.List.of(),
            java.util.List.of(),
            java.util.List.of(),
            java.util.List.of(),
            java.util.List.of(),
            null);
    assertThat(changed).isNotEqualTo(first);
  }

  @Test
  void unavailableProductionPoliciesDenyDecisions() {
    var policies = new UnavailableReportPolicies();
    assertThatThrownBy(() -> policies.version())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("report");
  }

  @Test
  void pdfPreservesCyrillicAndPaginatesLongReportWithoutHostFonts() throws Exception {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    f.successfulSources();
    f.tasks.set(
        0,
        new SeasonReport.TaskResult(
            f.tasks.get(0).id(), "Обязательная работа: Проверить климат <безопасно>", true));
    String title = "Итоговый отчёт: Сезон весны. ".repeat(400);
    var draft =
        f.completion.generate(
            f.plan.id(), title, com.seasonplan.identity.api.ActorRole.FAIRY_PLANNER, "planner");
    var exporter = new SnapshotReportExporter();
    try (var pdf =
        org.apache.pdfbox.Loader.loadPDF(
            exporter.render(draft.approve("guardian", f.now), "pdf"))) {
      assertThat(pdf.getNumberOfPages()).isGreaterThan(1);
      String text =
          new org.apache.pdfbox.text.PDFTextStripper().getText(pdf).replaceAll("\\s+", "");
      assertThat(text)
          .contains("Обязательнаяработа:Проверитьклимат<безопасно>")
          .contains(title.replaceAll("\\s+", ""))
          .doesNotContain("[U+");
      for (var page : pdf.getPages()) {
        for (var name : page.getResources().getFontNames()) {
          assertThat(page.getResources().getFont(name).isEmbedded()).isTrue();
        }
      }
    }
  }

  @Test
  void exportsAreRealApprovedDocumentsAndEscapeMarkup() throws Exception {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    f.successfulSources();
    var draft =
        f.completion.generate(
            f.plan.id(),
            "<script>alert(1)</script>",
            com.seasonplan.identity.api.ActorRole.FAIRY_PLANNER,
            "planner");
    var exporter = new SnapshotReportExporter();
    assertThatThrownBy(() -> exporter.render(draft, "pdf"))
        .isInstanceOf(IllegalArgumentException.class);
    var approved = draft.approve("guardian", f.now);
    assertThat(
            new String(exporter.render(approved, "html"), java.nio.charset.StandardCharsets.UTF_8))
        .contains("&lt;script&gt;")
        .doesNotContain("<script>");
    try (var document = org.apache.pdfbox.Loader.loadPDF(exporter.render(approved, "pdf"))) {
      assertThat(document.getNumberOfPages()).isPositive();
      assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(document))
          .contains(approved.id().toString());
    }
  }
}
