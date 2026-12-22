package com.seasonplan.season.application.port;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.season.api.EmergencyRestrictions.Attempt;
import com.seasonplan.season.api.OperationalSeasonControl.Decision;
import com.seasonplan.season.api.SeasonFacts;

/** Must classify the actual operation, not an HTTP supplied safety boolean. */
@FunctionalInterface
public interface EmergencyRestrictionPolicy {
  /** Returns the decide. */
  Decision decide(
      SeasonFacts season, Attempt attempt, java.util.Set<ActorRole> roles, String actorId);
}
