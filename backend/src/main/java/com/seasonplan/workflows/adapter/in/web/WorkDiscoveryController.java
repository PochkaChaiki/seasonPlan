package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.shared.application.QueryPage;
import com.seasonplan.work.api.WorkDiscovery;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for work discovery. */
@RestController
@PreAuthorize("isAuthenticated()")
public class WorkDiscoveryController {
  private final WorkDiscovery discovery;
  private final CurrentActorProvider actors;

  /** Creates the work discovery controller with its required collaborators. */
  public WorkDiscoveryController(WorkDiscovery discovery, CurrentActorProvider actors) {
    this.discovery = discovery;
    this.actors = actors;
  }

  /** Reads the participant's selected scope without selecting a plan. */
  @GetMapping("/me/tasks/open")
  public QueryPage<WorkDiscovery.OpenTask> openTasks(
      @RequestParam WorkDiscovery.Scope scope,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    return discovery.openTasks(actors.currentActor(), scope, new QueryPage.Request(limit, offset));
  }

  /** Reads categories permitted by the plan's pinned rules for task forms. */
  @GetMapping("/season-plans/{id}/task-creation-options")
  public WorkDiscovery.CreationOptions creationOptions(@PathVariable UUID id) {
    return discovery.creationOptions(actors.currentActor(), id);
  }

  @ExceptionHandler(WorkDiscovery.RegistrationRequired.class)
  @ResponseStatus(HttpStatus.FORBIDDEN)
  Map<String, String> registrationRequired(WorkDiscovery.RegistrationRequired error) {
    return Map.of("code", "PARTICIPANT_REGISTRATION_REQUIRED", "message", error.getMessage());
  }
}
