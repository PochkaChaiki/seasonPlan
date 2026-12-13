package com.seasonplan.work.application.port;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.work.api.ExecutionRequest;

/** Versioned owner authorization/evidence policy; no inferred execution permission matrix. */
public interface WorkExecutionPolicy {
  String version();

  void require(CurrentActor actor, ExecutionRequest request);
}
