package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.work.api.*;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@PreAuthorize("isAuthenticated()")
public class WorkExecutionController {
  private final WorkExecution execution;
  private final CurrentActorProvider actors;
  private final WorkQueries tasks;
  private final PlanReadAccess access;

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

  public record ExecutionBody(UUID operationId, ExecutionKind kind, String result) {}

  @PostMapping("/tasks/{taskId}/execution")
  public ExecutionFacts record(@PathVariable UUID taskId, @RequestBody ExecutionBody body) {
    return execution.record(
        new ExecutionRequest(body.operationId(), taskId, body.kind(), body.result()),
        actors.currentActor());
  }

  @GetMapping("/tasks/{taskId}/execution")
  public List<ExecutionFacts> history(@PathVariable UUID taskId) {
    access.require(tasks.get(taskId).seasonPlanId(), PlanReadPolicy.Capability.TASKS);
    return execution.history(taskId);
  }
}
