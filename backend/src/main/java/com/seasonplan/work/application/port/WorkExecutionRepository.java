package com.seasonplan.work.application.port;

import com.seasonplan.work.api.ExecutionFacts;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for work execution records. */
public interface WorkExecutionRepository {
  /** Finds the execution facts by operation ID. */
  Optional<ExecutionFacts> find(UUID operationId);

  /** Returns the history for work execution. */
  List<ExecutionFacts> history(UUID taskId);

  /** Inserts the facts. */
  void insert(ExecutionFacts facts);
}
