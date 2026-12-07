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
    public WorkTaskQueryController(WorkQueries tasks, WorkTaskQueries queries) { this.tasks = tasks; this.queries = queries; }
    @GetMapping("/tasks/{id}")
    public TaskFacts detail(@PathVariable UUID id) { return tasks.get(id); }
    @GetMapping("/season-plans/{id}/required-work")
    public List<RequiredWorkFacts> required(@PathVariable UUID id) { return queries.requiredWork(id); }
    @GetMapping("/season-plans/{id}/task-search")
    public List<TaskFacts> search(@PathVariable UUID id, @RequestParam(required = false) MagicTaskStatus status,
            @RequestParam(required = false) String talent, @RequestParam(required = false) String participantId,
            @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
        return queries.search(id, status, talent, participantId, limit, offset);
    }
}
