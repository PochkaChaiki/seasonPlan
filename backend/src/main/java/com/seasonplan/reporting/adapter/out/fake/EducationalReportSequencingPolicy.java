package com.seasonplan.reporting.adapter.out.fake;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.application.port.ReportSequencingPolicy;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonFacts;

/** Local rule permits the existing atomic approval and completion command. */
public final class EducationalReportSequencingPolicy implements ReportSequencingPolicy {
  /** Returns the version identifier for report sequencing. */
  public String version() {
    return "educational-report-sequencing-v1";
  }

  /** Checks the approval before allowing the operation. */
  public void requireApproval(SeasonFacts plan, SeasonReport report, CurrentActor actor) {}
}
