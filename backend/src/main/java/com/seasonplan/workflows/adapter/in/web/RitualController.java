package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.ritual.api.RitualCommands;
import com.seasonplan.ritual.api.RitualQueries;
import com.seasonplan.ritual.domain.RitualSession;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for ritual. */
@RestController
@PreAuthorize("isAuthenticated()")
public class RitualController {
  private final RitualCommands commands;
  private final RitualQueries queries;
  private final CurrentActorProvider actors;

  /** Creates a ritual controller with its required collaborators. */
  public RitualController(
      RitualCommands commands, RitualQueries queries, CurrentActorProvider actors) {
    this.commands = commands;
    this.queries = queries;
    this.actors = actors;
  }

  /** HTTP request body for start. */
  public record StartBody(UUID operationId) {}

  /** Starts the ritual. */
  @PostMapping("/season-plans/{id}/ritual-sessions")
  public RitualCommands.Started start(@PathVariable UUID id, @RequestBody StartBody body) {
    return commands.start(new RitualCommands.Start(body.operationId(), id), actors.currentActor());
  }

  /** Returns the event. */
  @PostMapping("/ritual-sessions/{id}/events")
  public RitualSession event(@PathVariable UUID id, @RequestBody EventBody body) {
    return commands.event(
        new RitualCommands.ProtocolEvent(id, body.type(), body.payload()), actors.currentActor());
  }

  /** HTTP request body for event. */
  public record EventBody(String type, String payload) {}

  /** Finishes the ritual. */
  @PostMapping("/ritual-sessions/{id}/finish")
  public RitualSession finish(@PathVariable UUID id, @RequestBody FinishBody body) {
    return commands.finish(
        new RitualCommands.Finish(id, body.failureCode(), body.failureMessage()),
        actors.currentActor());
  }

  /** HTTP request body for finish. */
  public record FinishBody(String failureCode, String failureMessage) {}

  /** Returns the history for ritual. */
  @GetMapping("/season-plans/{id}/ritual-sessions")
  public List<RitualSession> history(@PathVariable UUID id) {
    return queries.forPlan(id);
  }
}
