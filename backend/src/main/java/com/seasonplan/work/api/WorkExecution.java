package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;
import java.util.List;
import java.util.UUID;

/** Capability boundary for work execution. */
public interface WorkExecution {
  /** Records the work execution. */
  ExecutionFacts record(ExecutionRequest request, CurrentActor actor);

  /** Returns the history for work execution. */
  List<ExecutionFacts> history(UUID taskId);
}
