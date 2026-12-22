package com.seasonplan.workflows.application;

import com.seasonplan.pollen.api.PollenResources.HistoricalUsage;
import com.seasonplan.reporting.api.ApprovedReportEvidence;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.util.List;
import java.util.Optional;

/** Historical view of archived pollen demand. */
public final class ArchivedPollenDemandHistory {
  private final SeasonQueries seasons;
  private final ApprovedReportEvidence reports;

  /** Creates an archived pollen demand history from the supplied seasons and reports. */
  public ArchivedPollenDemandHistory(SeasonQueries seasons, ApprovedReportEvidence reports) {
    this.seasons = seasons;
    this.reports = reports;
  }

  /** Returns the archived usage. */
  public List<HistoricalUsage> archivedUsage() {
    return seasons.listPlans().stream()
        .filter(plan -> plan.status() == SeasonPlanStatus.ARCHIVED)
        .map(
            plan ->
                reports
                    .latestApproved(plan.id())
                    .filter(
                        report ->
                            report.snapshot().pollen() != null
                                && report.snapshot().materialRevision() == plan.materialRevision()))
        .flatMap(Optional::stream)
        .map(
            report ->
                new HistoricalUsage(
                    report.seasonPlanId(),
                    report.id(),
                    report.approvedAt(),
                    report.snapshot().materialRevision(),
                    report.snapshot().seasonType(),
                    report.snapshot().territories(),
                    report.snapshot().pollen()))
        .toList();
  }
}
