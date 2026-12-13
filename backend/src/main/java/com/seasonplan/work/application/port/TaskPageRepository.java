package com.seasonplan.work.application.port;

import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface TaskPageRepository {
  QueryPage<TaskFacts> search(
      UUID planId, MagicTaskStatus status, String talent, String assignee, QueryPage.Request page);

  List<TaskFacts> legacySearch(
      UUID planId, MagicTaskStatus status, String talent, String assignee, int limit, int offset);

  QueryPage<TaskFacts> overdue(UUID planId, Instant asOf, QueryPage.Request page);
}
