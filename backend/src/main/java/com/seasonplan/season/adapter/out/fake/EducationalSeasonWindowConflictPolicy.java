package com.seasonplan.season.adapter.out.fake;

import com.seasonplan.season.application.port.SeasonWindowConflictPolicy;
import com.seasonplan.season.domain.PlanningAcceptance.Stage;
import com.seasonplan.season.domain.SeasonPlanPolicy;
import com.seasonplan.season.domain.SeasonWindowCandidate;
import java.util.List;
import java.util.Map;

/** The historical territory/half-open rule is an educational policy, not business authority. */
public final class EducationalSeasonWindowConflictPolicy implements SeasonWindowConflictPolicy {
  @Override
  public String version() {
    return "educational-territory-half-open-v1";
  }

  @Override
  public Map<String, List<String>> conflicts(
      Stage stage, SeasonWindowCandidate subject, List<SeasonWindowCandidate> others) {
    return SeasonPlanPolicy.educationalWindowConflicts(subject, others);
  }
}
