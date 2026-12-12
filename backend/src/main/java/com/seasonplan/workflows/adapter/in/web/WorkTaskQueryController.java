package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.work.api.*;
import com.seasonplan.work.domain.MagicTaskStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.*;

@RestController
@PreAuthorize("isAuthenticated()")
public class WorkTaskQueryController {
    private final WorkQueries tasks;
    private final WorkTaskQueries queries;
    private final PlanReadAccess access;
    public WorkTaskQueryController(WorkQueries tasks, WorkTaskQueries queries, PlanReadAccess access) { this.tasks = tasks; this.queries = queries; this.access = access; }
    @GetMapping("/tasks/{id}")
    public TaskFacts detail(@PathVariable UUID id) { var task = tasks.get(id); access.require(task.seasonPlanId(), PlanReadPolicy.Capability.TASKS); return task; }
    @GetMapping("/season-plans/{id}/required-work")
    public List<RequiredWorkFacts> required(@PathVariable UUID id) { access.require(id, PlanReadPolicy.Capability.TASKS); return queries.requiredWork(id); }
    @GetMapping("/season-plans/{id}/task-search")
    public List<TaskFacts> search(@PathVariable UUID id, @RequestParam(required = false) MagicTaskStatus status,
            @RequestParam(required = false) String talent, @RequestParam(required = false) String participantId,
            @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
        access.require(id, PlanReadPolicy.Capability.TASKS); return queries.search(id, status, talent, participantId, limit, offset);
    }
}
