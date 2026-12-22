package com.seasonplan.work.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.application.port.AssignmentReplacementPolicy;

/** Fail-closed fallback when assignment replacement policy is not configured. */
public final class UnavailableAssignmentReplacementPolicy implements AssignmentReplacementPolicy {
  /** Returns the version identifier for assignment replacement. */
  public String version() {
    return "UNAVAILABLE";
  }

  /** Checks the actor before allowing the operation. */
  public void require(CurrentActor actor) {
    throw new com.seasonplan.work.api.WorkPolicyUnavailableException("assignment-replacement");
  }
}
