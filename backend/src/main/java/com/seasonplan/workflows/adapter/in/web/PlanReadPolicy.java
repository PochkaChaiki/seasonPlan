package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.*;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.season.api.PlanVisibility;
import static com.seasonplan.identity.api.ActorRole.*;
import static com.seasonplan.season.domain.SeasonPlanStatus.*;

final class PlanReadPolicy {
    enum Capability { PLAN, READINESS, TASKS, MEASUREMENTS, RESPONSE, POLLEN }
    private PlanReadPolicy() { }

    static void require(CurrentActor actor, String creator, SeasonPlanStatus status, Capability capability) {
        if (capability == Capability.PLAN) {
            if (PlanVisibility.forActor(actor).allows(creator, status)) return;
            throw new AccessDeniedForRoleException((ActorRole) null);
        }
        if (actor.roles().contains(CHIEF_GUARDIAN)
                || (actor.roles().contains(FAIRY_PLANNER) && actor.userId().toString().equals(creator))) return;
        if (status != null && status != DRAFT) {
            boolean preparation = status == APPROVED || status == RITUAL_READY || status == ACTIVE;
            boolean execution = status == ACTIVE;
            if (actor.roles().contains(TALENT_COORDINATOR) && preparation
                    && (capability == Capability.READINESS || capability == Capability.TASKS || capability == Capability.POLLEN)) return;
            if (actor.roles().contains(POLLEN_GUARDIAN) && (status == SUBMITTED || status == VERIFIED || preparation)
                    && (capability == Capability.READINESS || capability == Capability.POLLEN)) return;
            if (actor.roles().contains(CLIMATE_BALANCER) && execution
                    && (capability == Capability.MEASUREMENTS || capability == Capability.RESPONSE)) return;
            if (actor.roles().contains(MAGIC_ANOMALY_CONTROLLER) && execution
                    && capability == Capability.RESPONSE) return;
        }
        throw new AccessDeniedForRoleException((ActorRole) null);
    }
}
