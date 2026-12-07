package com.seasonplan.pollen.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.api.PollenResources.*;
import com.seasonplan.pollen.api.ReservationFacts;
import com.seasonplan.season.api.SeasonFacts;
import java.util.Objects;
import java.util.Set;

@FunctionalInterface
public interface PollenAmendmentPolicy {
    record Decision(boolean allowed, AmendmentMode mode, String policyVersion) {
        public Decision {
            if (allowed) Objects.requireNonNull(mode);
            if (policyVersion == null || policyVersion.isBlank() || policyVersion.length() > 200)
                throw new IllegalArgumentException("Valid amendment policy version required");
        }
    }
    Decision decide(Amend command, SeasonFacts plan, ReservationFacts current, Set<AmendmentMode> supported, CurrentActor actor);
}
