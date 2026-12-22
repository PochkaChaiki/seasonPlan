package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.work.api.AssignmentReplanning;
import com.seasonplan.work.api.ParticipantFacts;
import com.seasonplan.work.api.ParticipantQueries;
import com.seasonplan.work.api.ReplacementFacts;
import com.seasonplan.work.api.ReplacementRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for assignment replanning. */
@RestController
@PreAuthorize("isAuthenticated()")
public class AssignmentReplanningController {
  private final AssignmentReplanning replanning;
  private final ParticipantQueries participants;
  private final CurrentActorProvider actors;

  /** Creates an assignment replanning controller with its required collaborators. */
  public AssignmentReplanningController(
      AssignmentReplanning replanning,
      ParticipantQueries participants,
      CurrentActorProvider actors) {
    this.replanning = replanning;
    this.participants = participants;
    this.actors = actors;
  }

  /** HTTP request body for replacement. */
  public record ReplacementBody(UUID operationId, String participantId) {}

  /** Replaces the assignment replanning. */
  @PostMapping("/tasks/{taskId}/assignments/{assignmentId}/replace")
  public ReplacementFacts replace(
      @PathVariable UUID taskId,
      @PathVariable UUID assignmentId,
      @RequestBody ReplacementBody body) {
    return replanning.replace(
        new ReplacementRequest(body.operationId(), taskId, assignmentId, body.participantId()),
        actors.currentActor());
  }

  /** Returns the participant. */
  @GetMapping("/work-participants/{id}")
  public ParticipantFacts participant(@PathVariable String id) {
    return participants.get(id);
  }

  /** Returns the participants. */
  @GetMapping("/work-participants")
  public List<ParticipantFacts> participants(
      @RequestParam(required = false) String talent,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    return participants.find(talent, limit, offset);
  }
}
