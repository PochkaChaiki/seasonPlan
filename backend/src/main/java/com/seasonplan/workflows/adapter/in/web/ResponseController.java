package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.MagicIncident;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@PreAuthorize("isAuthenticated()")
public class ResponseController {
  private final ResponseCommands commands;
  private final CurrentActorProvider actors;
  private final PlanReadAccess access;

  public ResponseController(
      ResponseCommands commands, CurrentActorProvider actors, PlanReadAccess access) {
    this.commands = commands;
    this.actors = actors;
    this.access = access;
  }

  @PostMapping("/season-plans/{id}/response-commands")
  public ResponseCommands.Change execute(
      @PathVariable UUID id, @RequestBody ResponseCommands.Command request) {
    if (!id.equals(request.planId()))
      throw new IllegalArgumentException("response command plan mismatch");
    return commands.execute(request, actors.currentActor());
  }

  @GetMapping("/season-plans/{id}/response-history")
  public List<ResponseCommands.Change> history(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.RESPONSE);
    return commands.history(id);
  }

  @GetMapping("/season-plans/{id}/incidents")
  public List<MagicIncident> incidents(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.RESPONSE);
    return commands.incidents(id);
  }

  @GetMapping("/season-plans/{id}/corrections")
  public List<CorrectionAction> corrections(@PathVariable UUID id) {
    access.require(id, PlanReadPolicy.Capability.RESPONSE);
    return commands.corrections(id);
  }
}
