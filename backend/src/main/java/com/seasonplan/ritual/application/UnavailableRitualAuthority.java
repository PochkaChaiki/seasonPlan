package com.seasonplan.ritual.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.ritual.api.RitualPolicyUnavailableException;
import com.seasonplan.ritual.application.port.RitualAuthority;
import com.seasonplan.season.api.SeasonFacts;

public final class UnavailableRitualAuthority implements RitualAuthority {
  public void requireAvailable() {
    throw new RitualPolicyUnavailableException();
  }

  public String requireSuccessfulCompletion(
      SeasonFacts plan,
      com.seasonplan.ritual.domain.RitualSession session,
      com.seasonplan.ritual.api.RitualCommands.Started launch,
      CurrentActor actor) {
    throw new RitualPolicyUnavailableException();
  }

  public Sanction authorize(SeasonFacts plan, CurrentActor actor) {
    throw new RitualPolicyUnavailableException();
  }
}
