package com.seasonplan.work.api;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.work.domain.AssignmentStatus;
import java.util.List;
import java.util.UUID;

/** Public work preparation commands; persistence remains private to this module. */
public interface WorkPreparation {
  /** Creates the task. */
  TaskFacts createTask(UUID planId, TaskDraft draft, ActorRole role, String actorId);

  /** Updates the task. */
  TaskFacts updateTask(UUID id, TaskDraft draft, ActorRole role, String actorId);

  /** Updates the task statuses. */
  List<TaskFacts> updateTaskStatuses(
      UUID planId,
      List<UUID> ids,
      com.seasonplan.work.domain.MagicTaskStatus status,
      ActorRole role,
      String actorId);

  /** Lists the tasks by season plan. */
  List<TaskFacts> listTasksBySeasonPlan(UUID planId);

  /** Returns the task facts by ID. */
  TaskFacts get(UUID id);

  /** Assigns the fairy. */
  AssignmentFacts assignFairy(
      UUID taskId,
      String fairyId,
      String role,
      String talent,
      AssignmentStatus status,
      ActorRole actorRole,
      String actorId);

  /** Returns the assignments for task. */
  List<AssignmentFacts> assignmentsForTask(UUID id);
}
