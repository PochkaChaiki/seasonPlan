package com.seasonplan.season.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.domain.ApprovalCondition;

/** Validates an evidence reference and its scope for the named approval condition. */
public interface ApprovalConditionPolicy {
  String version();

  void requireValid(
      SeasonFacts plan, ApprovalCondition condition, String reference, CurrentActor actor);
}
