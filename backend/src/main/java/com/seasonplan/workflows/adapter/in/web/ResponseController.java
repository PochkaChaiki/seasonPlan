package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for response. */
@RestController
@PreAuthorize("isAuthenticated()")
public class ResponseController {
  private final ResponseCommands commands;
  private final CurrentActorProvider actors;
  private final PlanReadAccess access;

  /** Creates a response controller with its required collaborators. */
  public ResponseController(
      ResponseCommands commands, CurrentActorProvider actors, PlanReadAccess access) {
    this.commands = commands;
    this.actors = actors;
    this.access = access;
  }

  /** Executes the supplied response operation. */
  @PostMapping("/season-plans/{id}/response-commands")
  public ResponseCommands.Change execute(
      @PathVariable UUID id, @RequestBody ResponseCommands.Command request) {
    if (!id.equals(request.planId())) {
      throw new IllegalArgumentException("response command plan mismatch");
    }
    return commands.execute(request, actors.currentActor());
  }

  /** Returns the history for response. */
  @GetMapping("/season-plans/{id}/response-history")
  public List<ResponseCommands.Change> history(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.RESPONSE);
    return commands.history(id);
  }

  /** Returns the incidents. */
  @GetMapping("/season-plans/{id}/incidents")
  public List<MagicIncident> incidents(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.RESPONSE);
    return commands.incidents(id);
  }

  /** Returns the corrections. */
  @GetMapping("/season-plans/{id}/corrections")
  public List<CorrectionAction> corrections(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.RESPONSE);
    return commands.corrections(id);
  }
}
