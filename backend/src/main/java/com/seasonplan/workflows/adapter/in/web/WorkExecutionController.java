package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.work.api.*;
import com.seasonplan.identity.api.CurrentActorProvider;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.*;

@RestController
@PreAuthorize("isAuthenticated()")
public class WorkExecutionController {
    private final WorkExecution execution;
    private final CurrentActorProvider actors;
    public WorkExecutionController(WorkExecution execution, CurrentActorProvider actors) { this.execution = execution; this.actors = actors; }
    public record ExecutionBody(UUID operationId, ExecutionKind kind, String result) { }
    @PostMapping("/tasks/{taskId}/execution")
    public ExecutionFacts record(@PathVariable UUID taskId, @RequestBody ExecutionBody body) {
        return execution.record(new ExecutionRequest(body.operationId(), taskId, body.kind(), body.result()), actors.currentActor());
    }
    @GetMapping("/tasks/{taskId}/execution")
    public List<ExecutionFacts> history(@PathVariable UUID taskId) { return execution.history(taskId); }
}
