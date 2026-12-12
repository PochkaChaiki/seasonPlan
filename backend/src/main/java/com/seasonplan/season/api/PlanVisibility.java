package com.seasonplan.season.api;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.domain.SeasonPlanStatus;

import java.util.EnumSet;
import java.util.List;

import static com.seasonplan.identity.api.ActorRole.*;
import static com.seasonplan.season.domain.SeasonPlanStatus.*;

/** PLAN read facts shared by detail and discovery; other capabilities have separate rules. */
public record PlanVisibility(boolean all, String creator, List<SeasonPlanStatus> statuses) {
    public PlanVisibility {
        statuses = List.copyOf(statuses);
    }

    public static PlanVisibility forActor(CurrentActor actor) {
        var roles = actor.roles();
        var statuses = EnumSet.noneOf(SeasonPlanStatus.class);
        if (roles.contains(TALENT_COORDINATOR)) statuses.addAll(EnumSet.of(APPROVED, RITUAL_READY, ACTIVE));
        if (roles.contains(POLLEN_GUARDIAN)) statuses.addAll(EnumSet.of(SUBMITTED, VERIFIED, APPROVED, RITUAL_READY, ACTIVE));
        if (roles.contains(CLIMATE_BALANCER) || roles.contains(MAGIC_ANOMALY_CONTROLLER)) statuses.add(ACTIVE);
        return new PlanVisibility(roles.contains(CHIEF_GUARDIAN),
                roles.contains(FAIRY_PLANNER) ? actor.userId().toString() : null, List.copyOf(statuses));
    }

    public boolean allows(String planCreator, SeasonPlanStatus status) {
        return all || (creator != null && creator.equals(planCreator)) || (status != null && statuses.contains(status));
    }

    public void requireDiscovery() {
        if (!all && creator == null && statuses.isEmpty()) throw new AccessDeniedForRoleException((ActorRole) null);
    }
}
