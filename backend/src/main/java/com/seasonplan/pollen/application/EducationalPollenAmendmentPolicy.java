package com.seasonplan.pollen.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.api.PollenResources.Amend;
import com.seasonplan.pollen.api.PollenResources.AmendmentMode;
import com.seasonplan.pollen.api.ReservationFacts;
import com.seasonplan.pollen.application.port.PollenAmendmentPolicy;
import com.seasonplan.pollen.domain.PollenReservationStatus;
import com.seasonplan.season.api.SeasonFacts;
import java.util.Set;

/** Educational confirmed-agreement replacement; not a production provider policy. */
public final class EducationalPollenAmendmentPolicy implements PollenAmendmentPolicy {
  public static final String POLICY_VERSION = "educational-pollen-amendment-v1";
  public static final String CAPABILITY_VERSION = "educational-atomic-replacement-v1";

  @Override
  public Decision decide(
      Amend command,
      SeasonFacts plan,
      ReservationFacts current,
      Set<AmendmentMode> supported,
      CurrentActor actor) {
    return new Decision(
        current.status() == PollenReservationStatus.CONFIRMED
            && supported.contains(AmendmentMode.ATOMIC_PENDING_REPLACEMENT),
        AmendmentMode.ATOMIC_PENDING_REPLACEMENT,
        POLICY_VERSION);
  }
}
