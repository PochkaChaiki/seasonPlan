package com.seasonplan.work.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.application.port.ParticipantProvisionPolicy;

/** Fail-closed fallback when participant provision policy is not configured. */
public final class UnavailableParticipantProvisionPolicy implements ParticipantProvisionPolicy {
  /** Returns the version identifier for participant provision. */
  public String version() {
    return "UNAVAILABLE";
  }

  /** Checks the actor before allowing the operation. */
  public void require(CurrentActor actor) {
    throw new com.seasonplan.work.api.WorkPolicyUnavailableException("participant-provision");
  }
}
