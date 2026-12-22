package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.season.api.SeasonApprovalEvidence;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for season approval evidence. */
@RestController
@RequestMapping("/season-plans/{id}")
public final class SeasonApprovalEvidenceController {
  private final SeasonApprovalEvidence decisions;
  private final CurrentActorProvider actors;

  /** Creates a season approval evidence controller from the supplied decisions and actors. */
  public SeasonApprovalEvidenceController(
      SeasonApprovalEvidence decisions, CurrentActorProvider actors) {
    this.decisions = decisions;
    this.actors = actors;
  }

  /** Condition for season approval evidence controller. */
  public record Condition(long materialRevision, String evidenceReference) {}

  /** Renewal for season approval evidence controller. */
  public record Renewal(long materialRevision) {}

  /** Sanction for season approval evidence controller. */
  public record Sanction(long materialRevision, UUID operationId) {}

  /** Returns the satisfy. */
  @PostMapping("/approval-conditions/{key}/evidence")
  public SeasonApprovalEvidence.ConditionReceipt satisfy(
      @PathVariable UUID id, @PathVariable String key, @RequestBody Condition body) {
    return decisions.satisfy(
        id, body.materialRevision(), key, body.evidenceReference(), actors.currentActor());
  }

  /** Renews the calendar. */
  @PostMapping("/calendar-renewals")
  public SeasonApprovalEvidence.CalendarRenewal renewCalendar(
      @PathVariable UUID id, @RequestBody Renewal body) {
    return decisions.renewCalendar(id, body.materialRevision(), actors.currentActor());
  }

  /** Returns the sanction. */
  @PostMapping("/ritual-sanctions")
  public SeasonApprovalEvidence.LaunchSanction sanction(
      @PathVariable UUID id, @RequestBody Sanction body) {
    return decisions.sanction(
        id, body.materialRevision(), body.operationId(), actors.currentActor());
  }
}
