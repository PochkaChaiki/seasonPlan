package com.seasonplan.reporting.adapter.out.fake;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.application.port.ReportSequencingPolicy;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonFacts;

/** Local rule permits the existing atomic approval and completion command. */
public final class EducationalReportSequencingPolicy implements ReportSequencingPolicy {
  public String version() {
    return "educational-report-sequencing-v1";
  }

  public void requireApproval(SeasonFacts plan, SeasonReport report, CurrentActor actor) {}
}
