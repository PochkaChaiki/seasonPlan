package com.seasonplan.season.api;

import static com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN;
import static com.seasonplan.identity.api.ActorRole.CLIMATE_BALANCER;
import static com.seasonplan.identity.api.ActorRole.FAIRY_PLANNER;
import static com.seasonplan.identity.api.ActorRole.MAGIC_ANOMALY_CONTROLLER;
import static com.seasonplan.identity.api.ActorRole.POLLEN_GUARDIAN;
import static com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR;
import static com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE;
import static com.seasonplan.season.domain.SeasonPlanStatus.APPROVED;
import static com.seasonplan.season.domain.SeasonPlanStatus.RITUAL_READY;
import static com.seasonplan.season.domain.SeasonPlanStatus.SUBMITTED;
import static com.seasonplan.season.domain.SeasonPlanStatus.VERIFIED;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.util.EnumSet;
import java.util.List;

/** PLAN read facts shared by detail and discovery; other capabilities have separate rules. */
public record PlanVisibility(boolean all, String creator, List<SeasonPlanStatus> statuses) {
  /** Initializes the plan visibility and validates its inputs. */
  public PlanVisibility {
    statuses = List.copyOf(statuses);
  }

  /** Resolves the plan visibility for the supplied actor. */
  public static PlanVisibility forActor(CurrentActor actor) {
    var roles = actor.roles();
    var statuses = EnumSet.noneOf(SeasonPlanStatus.class);
    if (roles.contains(TALENT_COORDINATOR)) {
      statuses.addAll(EnumSet.of(APPROVED, RITUAL_READY, ACTIVE));
    }
    if (roles.contains(POLLEN_GUARDIAN)) {
      statuses.addAll(EnumSet.of(SUBMITTED, VERIFIED, APPROVED, RITUAL_READY, ACTIVE));
    }
    if (roles.contains(CLIMATE_BALANCER) || roles.contains(MAGIC_ANOMALY_CONTROLLER)) {
      statuses.add(ACTIVE);
    }
    return new PlanVisibility(
        roles.contains(CHIEF_GUARDIAN),
        roles.contains(FAIRY_PLANNER) ? actor.userId().toString() : null,
        List.copyOf(statuses));
  }

  /** Tests whether the supplied facts satisfy the plan visibility check. */
  public boolean allows(String planCreator, SeasonPlanStatus status) {
    return all
        || (creator != null && creator.equals(planCreator))
        || (status != null && statuses.contains(status));
  }

  /** Checks the discovery before allowing the operation. */
  public void requireDiscovery() {
    if (!all && creator == null && statuses.isEmpty()) {
      throw new AccessDeniedForRoleException((ActorRole) null);
    }
  }
}
