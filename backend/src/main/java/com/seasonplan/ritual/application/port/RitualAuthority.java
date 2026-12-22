package com.seasonplan.ritual.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.SeasonFacts;

/** Approved revision-bound Chief Guardian sanction; no educational production default. */
public interface RitualAuthority {
  /** Sanction for ritual authority. */
  record Sanction(long approvedRevision, String sanctionId, String policyVersion) {}

  /** Rejects operations when ritual authority is unavailable. */
  void requireAvailable();

  /** Checks the successful completion before allowing the operation. */
  String requireSuccessfulCompletion(
      SeasonFacts plan,
      com.seasonplan.ritual.domain.RitualSession session,
      com.seasonplan.ritual.api.RitualCommands.Started launch,
      CurrentActor actor);

  /** Authorizes the ritual authority. */
  Sanction authorize(SeasonFacts plan, CurrentActor actor);
}
