package com.seasonplan.pollen.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.api.PollenResources.*;

/** Versioned formula and evidence sufficiency. No built-in number or historical scope. */
@FunctionalInterface
public interface PollenDemandPolicy {
    Estimate calculate(DemandInput input, CurrentActor actor);
}
