package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.season.api.OperationalSeasonControl;
import com.seasonplan.season.api.OperationalSeasonControl.Command;
import com.seasonplan.season.api.OperationalSeasonControl.Kind;
import com.seasonplan.season.api.OperationalSeasonControl.Receipt;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for season control. */
@RestController
@PreAuthorize("isAuthenticated()")
public class SeasonControlController {
  private final OperationalSeasonControl control;
  private final CurrentActorProvider actors;

  /** Creates a season control controller from the supplied control and actors. */
  public SeasonControlController(OperationalSeasonControl control, CurrentActorProvider actors) {
    this.control = control;
    this.actors = actors;
  }

  /** HTTP request body for season control controller. */
  public record Body(
      UUID operationId, UUID editVersion, Kind kind, String reason, UUID stabilizationId) {}

  /** Executes the supplied season control operation. */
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
