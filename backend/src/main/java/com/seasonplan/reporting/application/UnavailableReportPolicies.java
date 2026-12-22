package com.seasonplan.reporting.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.application.port.ComparisonPolicy;
import com.seasonplan.reporting.application.port.KpiPolicy;
import com.seasonplan.reporting.application.port.ReportSequencingPolicy;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonFacts;
import java.util.List;

/** Fail-closed fallback when report policies is not configured. */
public final class UnavailableReportPolicies
    implements KpiPolicy, ComparisonPolicy, ReportSequencingPolicy {
  /** Returns the version identifier for report policies. */
  public String version() {
    throw new com.seasonplan.reporting.api.ReportPolicyUnavailableException();
  }

  /** Calculates the report policies. */
  public SeasonReport.Kpis calculate(SeasonReport.Snapshot snapshot) {
    version();
    throw new AssertionError();
  }

  /** Selects the report policies. */
  public List<SeasonReport> select(SeasonReport current, List<SeasonReport> candidates) {
    version();
    throw new AssertionError();
  }

  /** Checks the approval before allowing the operation. */
  public void requireApproval(SeasonFacts plan, SeasonReport report, CurrentActor actor) {
    version();
  }
}
