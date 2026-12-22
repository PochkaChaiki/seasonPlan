package com.seasonplan.work.application;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.api.ExecutionRequest;
import com.seasonplan.work.application.port.WorkExecutionPolicy;

/** Fail-closed fallback when work execution policy is not configured. */
public final class UnavailableWorkExecutionPolicy implements WorkExecutionPolicy {
  /** Returns the version identifier for work execution. */
  public String version() {
    return "UNAVAILABLE";
  }

  /** Checks the actor and request before allowing the operation. */
  public void require(CurrentActor actor, ExecutionRequest request) {
    throw new com.seasonplan.work.api.WorkPolicyUnavailableException("work-execution");
  }
}
