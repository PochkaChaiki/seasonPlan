package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditQueries;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.UserReferenceQueries;
import java.time.Instant;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** HTTP endpoints for audit query. */
@RestController
@PreAuthorize("isAuthenticated()")
public class AuditQueryController {
  private final AuditQueries audit;
  private final CurrentActorProvider actors;
  private final UserReferenceQueries users;

  /** Creates an audit query controller with its required collaborators. */
  public AuditQueryController(
      AuditQueries audit, CurrentActorProvider actors, UserReferenceQueries users) {
    this.audit = audit;
    this.actors = actors;
    this.users = users;
  }

  /** Searches for the audit queries by season plan ID. */
  @GetMapping("/audit-log")
  public AuditQueries.Page search(
      @RequestParam(required = false) UUID seasonPlanId,
      @RequestParam(required = false) String objectId,
      @RequestParam(required = false) String actorId,
      @RequestParam(required = false) AuditAction action,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to,
      @RequestParam(defaultValue = "50") int limit,
      @RequestParam(defaultValue = "0") int offset) {
    var actor = actors.currentActor();
    if (users.findActiveUser(actor.userId()).isEmpty()) {
      throw new AccessDeniedException("active account is required");
    }
    LifecycleAccessPolicy.planReadCreator(actor);
    AuditQueries.Filter filter;
    try {
      filter =
          new AuditQueries.Filter(seasonPlanId, objectId, actorId, action, from, to, limit, offset);
    } catch (IllegalArgumentException invalid) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid audit query filter");
    }
    return audit.searchVisible(filter, actor);
  }
}
