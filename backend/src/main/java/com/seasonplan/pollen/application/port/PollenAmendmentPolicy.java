package com.seasonplan.pollen.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.api.PollenResources.Amend;
import com.seasonplan.pollen.api.PollenResources.AmendmentMode;
import com.seasonplan.pollen.api.ReservationFacts;
import com.seasonplan.season.api.SeasonFacts;
import java.util.Objects;
import java.util.Set;

/** Decision rules for pollen amendment. */
@FunctionalInterface
public interface PollenAmendmentPolicy {
  /** Outcome and supporting details of the pollen amendment policy check. */
  record Decision(boolean allowed, AmendmentMode mode, String policyVersion) {
    public Decision {
      if (allowed) {
        Objects.requireNonNull(mode);
      }
      if (policyVersion == null || policyVersion.isBlank() || policyVersion.length() > 200) {
        throw new IllegalArgumentException("Valid amendment policy version required");
      }
    }
  }

  /** Returns the decide. */
  Decision decide(
      Amend command,
      SeasonFacts plan,
      ReservationFacts current,
      Set<AmendmentMode> supported,
      CurrentActor actor);
}
