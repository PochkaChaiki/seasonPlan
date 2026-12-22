package com.seasonplan.workflows.adapter.in.web;

import static com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN;
import static com.seasonplan.identity.api.ActorRole.CLIMATE_BALANCER;
import static com.seasonplan.identity.api.ActorRole.FAIRY_PLANNER;
import static com.seasonplan.identity.api.ActorRole.MAGIC_ANOMALY_CONTROLLER;
import static com.seasonplan.identity.api.ActorRole.POLLEN_GUARDIAN;
import static com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR;
import static com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE;
import static com.seasonplan.season.domain.SeasonPlanStatus.APPROVED;
import static com.seasonplan.season.domain.SeasonPlanStatus.DRAFT;
import static com.seasonplan.season.domain.SeasonPlanStatus.RITUAL_READY;
import static com.seasonplan.season.domain.SeasonPlanStatus.SUBMITTED;
import static com.seasonplan.season.domain.SeasonPlanStatus.VERIFIED;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.PlanVisibility;
import com.seasonplan.season.domain.SeasonPlanStatus;

final class PlanReadPolicy {
  enum Capability {
    PLAN,
    READINESS,
    TASKS,
    MEASUREMENTS,
    RESPONSE,
    POLLEN
  }

  private PlanReadPolicy() {}

  static void require(
      CurrentActor actor, String creator, SeasonPlanStatus status, Capability capability) {
    if (capability == Capability.PLAN) {
      if (PlanVisibility.forActor(actor).allows(creator, status)) {
        return;
      }
      throw new AccessDeniedForRoleException((ActorRole) null);
    }
    if (actor.roles().contains(CHIEF_GUARDIAN)
        || (actor.roles().contains(FAIRY_PLANNER) && actor.userId().toString().equals(creator))) {
      return;
    }
    if (status != null && status != DRAFT) {
      boolean preparation = status == APPROVED || status == RITUAL_READY || status == ACTIVE;
      boolean execution = status == ACTIVE;
      if (actor.roles().contains(TALENT_COORDINATOR)
          && preparation
          && (capability == Capability.READINESS
              || capability == Capability.TASKS
              || capability == Capability.POLLEN)) {
        return;
      }
      if (actor.roles().contains(POLLEN_GUARDIAN)
          && (status == SUBMITTED || status == VERIFIED || preparation)
          && (capability == Capability.READINESS || capability == Capability.POLLEN)) {
        return;
      }
      if (actor.roles().contains(CLIMATE_BALANCER)
          && execution
          && (capability == Capability.MEASUREMENTS || capability == Capability.RESPONSE)) {
        return;
      }
      if (actor.roles().contains(MAGIC_ANOMALY_CONTROLLER)
          && execution
          && capability == Capability.RESPONSE) {
        return;
      }
    }
    throw new AccessDeniedForRoleException((ActorRole) null);
  }
}
