package com.seasonplan.ritual.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.SeasonFacts;

/** Approved revision-bound Chief Guardian sanction; no educational production default. */
public interface RitualAuthority {
  record Sanction(long approvedRevision, String sanctionId, String policyVersion) {}

  void requireAvailable();

  String requireSuccessfulCompletion(
      SeasonFacts plan,
      com.seasonplan.ritual.domain.RitualSession session,
      com.seasonplan.ritual.api.RitualCommands.Started launch,
      CurrentActor actor);

  Sanction authorize(SeasonFacts plan, CurrentActor actor);
}
