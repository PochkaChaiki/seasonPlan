package com.seasonplan.pollen.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.api.PollenResources.DemandInput;
import com.seasonplan.pollen.api.PollenResources.Estimate;

/** Versioned formula and evidence sufficiency. No built-in number or historical scope. */
@FunctionalInterface
public interface PollenDemandPolicy {
  /** Calculates the pollen demand. */
  Estimate calculate(DemandInput input, CurrentActor actor);
}
