package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.work.api.*;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@PreAuthorize("isAuthenticated()")
public class AssignmentReplanningController {
  private final AssignmentReplanning replanning;
  private final ParticipantQueries participants;
  private final CurrentActorProvider actors;

  public AssignmentReplanningController(
      AssignmentReplanning replanning,
      ParticipantQueries participants,
      CurrentActorProvider actors) {
    this.replanning = replanning;
    this.participants = participants;
    this.actors = actors;
  }

  public record ReplacementBody(UUID operationId, String participantId) {}

  @PostMapping("/tasks/{taskId}/assignments/{assignmentId}/replace")
  public ReplacementFacts replace(
      @PathVariable UUID taskId,
      @PathVariable UUID assignmentId,
      @RequestBody ReplacementBody body) {
    return replanning.replace(
        new ReplacementRequest(body.operationId(), taskId, assignmentId, body.participantId()),
        actors.currentActor());
  }

  @GetMapping("/work-participants/{id}")
  public ParticipantFacts participant(@PathVariable String id) {
    return participants.get(id);
  }

  @GetMapping("/work-participants")
  public List<ParticipantFacts> participants(
      @RequestParam(required = false) String talent,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    return participants.find(talent, limit, offset);
  }
}
