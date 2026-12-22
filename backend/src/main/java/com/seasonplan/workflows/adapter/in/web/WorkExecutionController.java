package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.work.api.ExecutionFacts;
import com.seasonplan.work.api.ExecutionKind;
import com.seasonplan.work.api.ExecutionRequest;
import com.seasonplan.work.api.WorkExecution;
import com.seasonplan.work.api.WorkQueries;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for work execution. */
@RestController
@PreAuthorize("isAuthenticated()")
public class WorkExecutionController {
  private final WorkExecution execution;
  private final CurrentActorProvider actors;
  private final WorkQueries tasks;
  private final PlanReadAccess access;

  /** Creates a work execution controller with its required collaborators. */
  public WorkExecutionController(
      WorkExecution execution,
      CurrentActorProvider actors,
      WorkQueries tasks,
      PlanReadAccess access) {
    this.execution = execution;
    this.actors = actors;
    this.tasks = tasks;
    this.access = access;
  }

  /** HTTP request body for execution. */
  public record ExecutionBody(UUID operationId, ExecutionKind kind, String result) {}

  /** Records the work execution. */
  @PostMapping("/tasks/{taskId}/execution")
  public ExecutionFacts record(@PathVariable UUID taskId, @RequestBody ExecutionBody body) {
    return execution.record(
        new ExecutionRequest(body.operationId(), taskId, body.kind(), body.result()),
        actors.currentActor());
  }

  /** Returns the history for work execution. */
  @GetMapping("/tasks/{taskId}/execution")
  public List<ExecutionFacts> history(@PathVariable UUID taskId) {
    access.require(tasks.get(taskId).seasonPlanId(), PlanReadPolicy.Capability.TASKS);
    return execution.history(taskId);
  }
}
