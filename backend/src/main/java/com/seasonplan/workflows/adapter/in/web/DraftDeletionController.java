package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.pollen.api.PollenTreeUnavailableException;
import com.seasonplan.season.api.DraftDeletionBlockedException;
import com.seasonplan.season.api.DraftDeletionBlockedException.Reason;
import com.seasonplan.season.api.SeasonDraftDeletion;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** HTTP entry point for owner-planner draft deletion. */
@RestController
public class DraftDeletionController {
  private final SeasonDraftDeletion deletion;
  private final PlanReadAccess access;

  /** Creates the draft deletion controller. */
  public DraftDeletionController(SeasonDraftDeletion deletion, PlanReadAccess access) {
    this.deletion = deletion;
    this.access = access;
  }

  /** Deletes exactly the draft version identified by the strong If-Match token. */
  @DeleteMapping("/season-plans/{id}")
  @PreAuthorize("hasRole('FAIRY_PLANNER')")
  public ResponseEntity<Void> delete(@PathVariable UUID id, @RequestHeader HttpHeaders headers) {
    var actor = access.activeActor();
    deletion.delete(id, PlanEditPrecondition.parse(headers.get(HttpHeaders.IF_MATCH)), actor);
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }

  @ExceptionHandler(DraftDeletionBlockedException.class)
  ResponseEntity<Map<String, String>> blocked(DraftDeletionBlockedException failure) {
    var status =
        failure.reason() == Reason.EVIDENCE_UNAVAILABLE
            ? HttpStatus.SERVICE_UNAVAILABLE
            : HttpStatus.CONFLICT;
    return ResponseEntity.status(status)
        .body(
            Map.of(
                "code", "PLAN_DELETE_" + failure.reason().name(), "message", failure.getMessage()));
  }

  @ExceptionHandler(PollenTreeUnavailableException.class)
  ResponseEntity<Map<String, String>> unavailable() {
    return blocked(new DraftDeletionBlockedException(Reason.EVIDENCE_UNAVAILABLE));
  }

  @ExceptionHandler(AccessDeniedForRoleException.class)
  ResponseEntity<Map<String, String>> forbidden() {
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .body(
            Map.of(
                "code", "ACCESS_DENIED", "message", "Only the owner planner can delete a draft."));
  }
}
