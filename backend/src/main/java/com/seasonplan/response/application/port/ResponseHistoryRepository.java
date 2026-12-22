package com.seasonplan.response.application.port;

import com.seasonplan.response.api.ResponseCommands.Change;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence operations for response history records. */
public interface ResponseHistoryRepository {
  /** Finds the change by operation ID. */
  Optional<Change> find(UUID operationId);

  /** Returns the history for response history. */
  List<Change> history(UUID planId);

  /** Inserts the change. */
  void insert(Change change);
}
