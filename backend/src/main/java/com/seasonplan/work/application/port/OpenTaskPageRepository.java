package com.seasonplan.work.application.port;

import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.api.WorkDiscovery;

/** Bounded projection of open tasks under a trusted participant scope. */
public interface OpenTaskPageRepository {
  /** Filters by scope before applying the task page boundary. */
  QueryPage<WorkDiscovery.OpenTask> page(
      String participantId, WorkDiscovery.Scope scope, QueryPage.Request page);
}
