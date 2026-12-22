package com.seasonplan.work.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.api.ExecutionRequest;

/** Versioned owner authorization/evidence policy; no inferred execution permission matrix. */
public interface WorkExecutionPolicy {
  /** Returns the version identifier for work execution. */
  String version();

  /** Checks the actor and request before allowing the operation. */
  void require(CurrentActor actor, ExecutionRequest request);
}
