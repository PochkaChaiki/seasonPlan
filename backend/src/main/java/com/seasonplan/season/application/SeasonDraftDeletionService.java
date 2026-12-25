package com.seasonplan.season.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.DraftDeletionBlockedException;
import com.seasonplan.season.api.DraftDeletionBlockedException.Reason;
import com.seasonplan.season.api.ResourceEvidenceSource;
import com.seasonplan.season.api.ResourceEvidenceSource.Reservation;
import com.seasonplan.season.api.ResourceEvidenceSource.Status;
import com.seasonplan.season.api.SeasonDraftDeletion;
import com.seasonplan.season.api.StalePlanEditException;
import com.seasonplan.season.application.port.SeasonDraftDeletionStore;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.util.Optional;
import java.util.UUID;

/** Serializes deletion with plan writes and pollen intent creation. */
public final class SeasonDraftDeletionService implements SeasonDraftDeletion {
  private final CommandTransaction transactions;
  private final SeasonPlanRepository plans;
  private final SeasonDraftDeletionStore deletion;
  private final ResourceEvidenceSource resources;
  private final AuditTrail audit;

  /** Creates the draft deletion command owner. */
  public SeasonDraftDeletionService(
      CommandTransaction transactions,
      SeasonPlanRepository plans,
      SeasonDraftDeletionStore deletion,
      ResourceEvidenceSource resources,
      AuditTrail audit) {
    this.transactions = transactions;
    this.plans = plans;
    this.deletion = deletion;
    this.resources = resources;
    this.audit = audit;
  }

  @Override
  public void delete(UUID id, UUID expectedVersion, CurrentActor actor) {
    if (!actor.roles().contains(ActorRole.FAIRY_PLANNER)) {
      throw new AccessDeniedForRoleException("Only the planner who owns this draft can delete it.");
    }
    String actorId = actor.userId().toString();
    transactions.execute(
        id,
        () -> {
          var plan = ServiceSupport.plan(plans, id);
          LifecycleAccessPolicy.requireDraftOwner(
              ActorRole.FAIRY_PLANNER, actorId, plan.createdBy());
          if (!plan.editVersion().equals(expectedVersion)) {
            throw new StalePlanEditException();
          }
          if (plan.status() != SeasonPlanStatus.DRAFT) {
            throw new DraftDeletionBlockedException(Reason.NOT_DRAFT);
          }
          deletion
              .blocker(id)
              .ifPresent(
                  reason -> {
                    throw new DraftDeletionBlockedException(reason);
                  });
          requireNoActiveReservation(id);
          plans.lockSeasonWindows();
          audit.append(id, AuditAction.SEASON_PLAN_DELETED, actorId, null);
          deletion.tombstone(id, expectedVersion);
          return null;
        });
  }

  private void requireNoActiveReservation(UUID id) {
    var latest = resources.latestFor(id);
    checkScope(id, latest, false);
    if (latest.filter(value -> value.status() != Status.REJECTED).isPresent()) {
      throw new DraftDeletionBlockedException(Reason.POLLEN_ACTIVE);
    }
    var confirmed = resources.confirmedFor(id);
    checkScope(id, confirmed, true);
    if (confirmed.isPresent()
        && latest.filter(value -> value.id().equals(confirmed.get().id())).isPresent()) {
      throw new DraftDeletionBlockedException(Reason.EVIDENCE_UNAVAILABLE);
    }
    if (confirmed.isPresent()) {
      throw new DraftDeletionBlockedException(Reason.POLLEN_ACTIVE);
    }
    var clearance = resources.draftDeletionClearance(id);
    if (clearance == null || clearance.isEmpty()) {
      throw new DraftDeletionBlockedException(Reason.EVIDENCE_UNAVAILABLE);
    }
    if (!clearance.get()) {
      throw new DraftDeletionBlockedException(Reason.POLLEN_ACTIVE);
    }
  }

  private static void checkScope(UUID id, Optional<Reservation> result, boolean confirmed) {
    if (result == null
        || result
            .filter(
                value ->
                    value.id() == null
                        || !id.equals(value.seasonPlanId())
                        || value.status() == null
                        || (confirmed && value.status() != Status.CONFIRMED))
            .isPresent()) {
      throw new DraftDeletionBlockedException(Reason.EVIDENCE_UNAVAILABLE);
    }
    if (result.filter(Reservation::unresolvedOperation).isPresent()) {
      throw new DraftDeletionBlockedException(Reason.POLLEN_PENDING);
    }
  }
}
