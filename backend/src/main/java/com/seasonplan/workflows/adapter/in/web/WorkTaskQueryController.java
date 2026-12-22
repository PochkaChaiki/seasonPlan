package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.work.api.RequiredWorkFacts;
import com.seasonplan.work.api.TaskFacts;
import com.seasonplan.work.api.WorkQueries;
import com.seasonplan.work.api.WorkTaskQueries;
import com.seasonplan.work.domain.MagicTaskStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for work task query. */
@RestController
@PreAuthorize("isAuthenticated()")
public class WorkTaskQueryController {
  private final WorkQueries tasks;
  private final WorkTaskQueries queries;
  private final PlanReadAccess access;

  /** Creates a work task query controller with its required collaborators. */
  public WorkTaskQueryController(
      WorkQueries tasks, WorkTaskQueries queries, PlanReadAccess access) {
    this.tasks = tasks;
    this.queries = queries;
    this.access = access;
  }

  /** Returns the detail. */
  @GetMapping("/tasks/{id}")
  public TaskFacts detail(@PathVariable UUID id) {
    var task = tasks.get(id);
    try {
      access.require(task.seasonPlanId(), PlanReadPolicy.Capability.TASKS);
    } catch (AccessDeniedForRoleException denied) {
      return queries.participantTask(id, access.activeActor());
    }
    return task;
  }

  /** Returns the required work task query. */
  @GetMapping("/season-plans/{id}/required-work")
  public List<RequiredWorkFacts> required(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.TASKS);
    return queries.requiredWork(id);
  }

  /** Searches for the task facts by ID. */
  @GetMapping("/season-plans/{id}/task-search")
  public List<TaskFacts> search(
      @PathVariable UUID id,
      @RequestParam(required = false) MagicTaskStatus status,
      @RequestParam(required = false) String talent,
      @RequestParam(required = false) String participantId,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    access.require(id, PlanReadPolicy.Capability.TASKS);
    return queries.search(id, status, talent, participantId, limit, offset);
  }
}
