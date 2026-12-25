package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.work.api.AssignmentFacts;
import com.seasonplan.work.api.AssignmentParticipation;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for assignment participation. */
@RestController
@PreAuthorize("isAuthenticated()")
public class AssignmentParticipationController {
  private final AssignmentParticipation participation;
  private final CurrentActorProvider actors;

  /** Creates an assignment participation controller from the supplied participation and actors. */
  public AssignmentParticipationController(
      AssignmentParticipation participation, CurrentActorProvider actors) {
    this.participation = participation;
    this.actors = actors;
  }

  /** Confirms the assignment participation. */
  @PostMapping("/tasks/{taskId}/assignments/{assignmentId}/confirm")
  public AssignmentFacts confirm(@PathVariable UUID taskId, @PathVariable UUID assignmentId) {
    return participation.confirm(taskId, assignmentId, actors.currentActor());
  }

  @ExceptionHandler(AssignmentParticipation.Superseded.class)
  ResponseEntity<Map<String, String>> superseded(AssignmentParticipation.Superseded error) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(Map.of("code", "ASSIGNMENT_SUPERSEDED", "message", error.getMessage()));
  }
}
