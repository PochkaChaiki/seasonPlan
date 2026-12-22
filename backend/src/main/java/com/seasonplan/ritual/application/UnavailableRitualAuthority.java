package com.seasonplan.ritual.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.ritual.api.RitualPolicyUnavailableException;
import com.seasonplan.ritual.application.port.RitualAuthority;
import com.seasonplan.season.api.SeasonFacts;

/** Fail-closed fallback when ritual authority is not configured. */
public final class UnavailableRitualAuthority implements RitualAuthority {
  /** Rejects operations when ritual authority is unavailable. */
  public void requireAvailable() {
    throw new RitualPolicyUnavailableException();
  }

  /** Checks the successful completion before allowing the operation. */
  public String requireSuccessfulCompletion(
      SeasonFacts plan,
      com.seasonplan.ritual.domain.RitualSession session,
      com.seasonplan.ritual.api.RitualCommands.Started launch,
      CurrentActor actor) {
    throw new RitualPolicyUnavailableException();
  }

  /** Authorizes the ritual authority. */
  public Sanction authorize(SeasonFacts plan, CurrentActor actor) {
    throw new RitualPolicyUnavailableException();
  }
}
