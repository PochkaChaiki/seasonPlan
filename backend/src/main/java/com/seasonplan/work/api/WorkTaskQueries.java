package com.seasonplan.work.api;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read operations for work task. */
public interface WorkTaskQueries {
  /** Only a trusted active account link and a current assignment grant participant access. */
  TaskFacts participantTask(UUID taskId, CurrentActor actor);

  /** Returns only the linked participant's proposed and confirmed rows, never superseded rows. */
  List<AssignmentFacts> participantAssignments(UUID taskId, CurrentActor actor);

  /** Applies trusted current-participant scope before database pagination. */
  QueryPage<TaskFacts> participantPage(
      UUID planId,
      MagicTaskStatus status,
      String talent,
      String assignee,
      QueryPage.Request page,
      CurrentActor actor);

  /** Searches for the task facts by plan ID. */
  List<TaskFacts> search(
      UUID planId,
      MagicTaskStatus status,
      String talent,
      String participantId,
      int limit,
      int offset);

  /** Returns the page. */
  QueryPage<TaskFacts> page(
      UUID planId, MagicTaskStatus status, String talent, String assignee, QueryPage.Request page);

  /** Returns the overdue work task. */
  QueryPage<TaskFacts> overdue(UUID planId, Instant asOf, QueryPage.Request page);

  /** Returns the required work. */
  List<RequiredWorkFacts> requiredWork(UUID planId);
}
