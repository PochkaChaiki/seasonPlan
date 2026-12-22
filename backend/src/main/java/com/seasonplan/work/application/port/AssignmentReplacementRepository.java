package com.seasonplan.work.application.port;

import com.seasonplan.work.api.ReplacementFacts;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for assignment replacement records. */
public interface AssignmentReplacementRepository {
  /** Finds the replacement facts by operation ID. */
  Optional<ReplacementFacts> find(UUID operationId);

  /** Inserts the facts. */
  void insert(ReplacementFacts facts);
}
