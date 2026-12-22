package com.seasonplan.work.api;

import java.util.List;
import java.util.UUID;

/** Read-only work snapshots. Returned lists and every element are immutable. */
public interface WorkQueries {
  /** Returns the task facts by task ID. */
  TaskFacts get(UUID taskId);

  /** Returns the tasks for plan. */
  List<TaskFacts> tasksForPlan(UUID planId);

  /** Returns the assignments for task. */
  List<AssignmentFacts> assignmentsForTask(UUID taskId);
}
