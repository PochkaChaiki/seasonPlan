package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.season.api.OperationalSeasonControl;
import com.seasonplan.season.api.OperationalSeasonControl.*;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@PreAuthorize("isAuthenticated()")
public class SeasonControlController {
  private final OperationalSeasonControl control;
  private final CurrentActorProvider actors;

  public SeasonControlController(OperationalSeasonControl control, CurrentActorProvider actors) {
    this.control = control;
    this.actors = actors;
  }

  public record Body(
      UUID operationId, UUID editVersion, Kind kind, String reason, UUID stabilizationId) {}

  @PostMapping("/season-plans/{id}/operational-decisions")
  public Receipt execute(@PathVariable UUID id, @RequestBody Body body) {
    return control.execute(
        new Command(
            body.operationId(),
            id,
            body.editVersion(),
            body.kind(),
            body.reason(),
            body.stabilizationId()),
        actors.currentActor());
  }
}
