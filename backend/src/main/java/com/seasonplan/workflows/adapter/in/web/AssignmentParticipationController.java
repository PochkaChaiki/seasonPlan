package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.work.api.AssignmentFacts;
import com.seasonplan.work.api.AssignmentParticipation;
import com.seasonplan.identity.api.CurrentActorProvider;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import java.util.UUID;

@RestController
@PreAuthorize("isAuthenticated()")
public class AssignmentParticipationController {
    private final AssignmentParticipation participation;
    private final CurrentActorProvider actors;
    public AssignmentParticipationController(AssignmentParticipation participation, CurrentActorProvider actors) {
        this.participation = participation; this.actors = actors;
    }
    @PostMapping("/tasks/{taskId}/assignments/{assignmentId}/confirm")
    public AssignmentFacts confirm(@PathVariable UUID taskId, @PathVariable UUID assignmentId) {
        return participation.confirm(taskId, assignmentId, actors.currentActor());
    }
}
