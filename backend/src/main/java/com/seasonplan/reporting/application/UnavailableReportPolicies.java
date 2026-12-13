package com.seasonplan.reporting.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.application.port.ComparisonPolicy;
import com.seasonplan.reporting.application.port.KpiPolicy;
import com.seasonplan.reporting.application.port.ReportSequencingPolicy;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonFacts;
import java.util.List;

public final class UnavailableReportPolicies
    implements KpiPolicy, ComparisonPolicy, ReportSequencingPolicy {
  public String version() {
    throw new com.seasonplan.reporting.api.ReportPolicyUnavailableException();
  }

  public SeasonReport.Kpis calculate(SeasonReport.Snapshot snapshot) {
    version();
    throw new AssertionError();
  }

  public List<SeasonReport> select(SeasonReport current, List<SeasonReport> candidates) {
    version();
    throw new AssertionError();
  }

  public void requireApproval(SeasonFacts plan, SeasonReport report, CurrentActor actor) {
    version();
  }
}
