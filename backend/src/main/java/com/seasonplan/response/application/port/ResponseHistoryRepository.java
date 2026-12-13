package com.seasonplan.response.application.port;

import com.seasonplan.response.api.ResponseCommands.Change;
import java.util.*;

public interface ResponseHistoryRepository {
  Optional<Change> find(UUID operationId);

  List<Change> history(UUID planId);

  void insert(Change change);
}
