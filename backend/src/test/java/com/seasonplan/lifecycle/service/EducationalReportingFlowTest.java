package com.seasonplan.lifecycle.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.adapter.out.export.SnapshotReportExporter;
import com.seasonplan.reporting.adapter.out.fake.EducationalReportSequencingPolicy;
import com.seasonplan.reporting.api.SeasonReporting;
import com.seasonplan.reporting.application.SeasonReportingService;
import com.seasonplan.reporting.application.UnavailableReportPolicies;
import com.seasonplan.reporting.application.port.SeasonReportRepository;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.application.SeasonQueryService;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EducationalReportingFlowTest {
  @Test
  void draftApprovalCompletionExportAndArchiveUseExistingOwnerSeams() {
    var f = new ExecutionTestFixture(SeasonPlanStatus.ACTIVE);
    f.successfulSources();
    var unavailable = new UnavailableReportPolicies();
    var reports =
        mock(SeasonReportRepository.class, org.mockito.AdditionalAnswers.delegatesTo(f.reportPort));
    doAnswer(invocation -> List.of(f.reportPort.latestApproved(f.plan.id()).orElseThrow()))
        .when(reports)
        .history(f.plan.id());
    var api =
        new SeasonReportingService(
            f.completion,
            reports,
            new SeasonQueryService(f.plans),
            f.transactions,
            f.audit,
            f.clock,
            unavailable,
            unavailable,
            new EducationalReportSequencingPolicy(),
            new SnapshotReportExporter());
    var planner = new CurrentActor(UUID.randomUUID(), "planner", Set.of(ActorRole.FAIRY_PLANNER));
    var chief = new CurrentActor(UUID.randomUUID(), "chief", Set.of(ActorRole.CHIEF_GUARDIAN));
    var draft = api.generate(f.plan.id(), "Season report", planner);
    assertThat(draft.blockers()).isEmpty();
    assertThat(api.approve(f.plan.id(), draft.id(), chief).status())
        .isEqualTo(SeasonReport.Status.APPROVED);
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.COMPLETED);
    assertThat(
            api.export(f.plan.id(), draft.version(), SeasonReporting.Format.HTML, chief).content())
        .isNotEmpty();
    api.archive(f.plan.id(), chief);
    assertThat(f.plans.findById(f.plan.id()).orElseThrow().status())
        .isEqualTo(SeasonPlanStatus.ARCHIVED);
  }
}
