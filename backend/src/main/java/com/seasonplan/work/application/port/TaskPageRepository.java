package com.seasonplan.work.application.port;

import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Persistence operations for task page records. */
public interface TaskPageRepository {
  /** Searches for the task facts by plan ID. */
  QueryPage<TaskFacts> search(
      UUID planId, MagicTaskStatus status, String talent, String assignee, QueryPage.Request page);

  /** Returns the legacy search. */
  List<TaskFacts> legacySearch(
      UUID planId, MagicTaskStatus status, String talent, String assignee, int limit, int offset);

  /** Returns the overdue task page. */
  QueryPage<TaskFacts> overdue(UUID planId, Instant asOf, QueryPage.Request page);
}
