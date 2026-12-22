package com.seasonplan.workflows.adapter.in.web;

import static com.seasonplan.season.domain.SeasonPlanStatus.ACTIVE;
import static com.seasonplan.season.domain.SeasonPlanStatus.APPROVED;
import static com.seasonplan.season.domain.SeasonPlanStatus.DRAFT;
import static com.seasonplan.season.domain.SeasonPlanStatus.RITUAL_READY;
import static com.seasonplan.season.domain.SeasonPlanStatus.SUBMITTED;
import static com.seasonplan.season.domain.SeasonPlanStatus.VERIFIED;
import static com.seasonplan.workflows.adapter.in.web.PlanReadPolicy.Capability.MEASUREMENTS;
import static com.seasonplan.workflows.adapter.in.web.PlanReadPolicy.Capability.PLAN;
import static com.seasonplan.workflows.adapter.in.web.PlanReadPolicy.Capability.POLLEN;
import static com.seasonplan.workflows.adapter.in.web.PlanReadPolicy.Capability.RESPONSE;
import static com.seasonplan.workflows.adapter.in.web.PlanReadPolicy.Capability.TASKS;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlanReadPolicyTest {
  private final UUID owner = UUID.randomUUID();

  private CurrentActor actor(ActorRole role) {
    return new CurrentActor(UUID.randomUUID(), "user", Set.of(role));
  }

  private void allowed(
      ActorRole role, SeasonPlanStatus status, PlanReadPolicy.Capability capability) {
    PlanReadPolicy.require(actor(role), owner.toString(), status, capability);
  }

  private void denied(
      ActorRole role, SeasonPlanStatus status, PlanReadPolicy.Capability capability) {
    assertThatThrownBy(() -> allowed(role, status, capability))
        .isInstanceOf(AccessDeniedForRoleException.class);
  }

  @Test
  void ownerAndChiefAreScoped() {
    var planner = new CurrentActor(owner, "planner", Set.of(ActorRole.FAIRY_PLANNER));
    PlanReadPolicy.require(planner, owner.toString(), DRAFT, TASKS);
    denied(ActorRole.FAIRY_PLANNER, ACTIVE, TASKS);
    allowed(ActorRole.CHIEF_GUARDIAN, DRAFT, MEASUREMENTS);
  }

  @Test
  void operationsAreLimitedByCapabilityAndPhase() {
    allowed(ActorRole.TALENT_COORDINATOR, APPROVED, TASKS);
    allowed(ActorRole.TALENT_COORDINATOR, APPROVED, POLLEN);
    allowed(ActorRole.TALENT_COORDINATOR, ACTIVE, TASKS);
    denied(ActorRole.TALENT_COORDINATOR, DRAFT, TASKS);
    denied(ActorRole.TALENT_COORDINATOR, ACTIVE, MEASUREMENTS);
    allowed(ActorRole.CLIMATE_BALANCER, ACTIVE, MEASUREMENTS);
    denied(ActorRole.CLIMATE_BALANCER, APPROVED, MEASUREMENTS);
    allowed(ActorRole.MAGIC_ANOMALY_CONTROLLER, ACTIVE, RESPONSE);
    denied(ActorRole.MAGIC_ANOMALY_CONTROLLER, APPROVED, RESPONSE);
    allowed(ActorRole.POLLEN_GUARDIAN, SUBMITTED, POLLEN);
    denied(ActorRole.POLLEN_GUARDIAN, DRAFT, POLLEN);
    denied(ActorRole.FAIRY_PARTICIPANT, ACTIVE, TASKS);
  }

  @Test
  void planVisibilityCoversEachRoleAndPhase() {
    var expected =
        java.util.Map.of(
            ActorRole.TALENT_COORDINATOR, Set.of(APPROVED, RITUAL_READY, ACTIVE),
            ActorRole.POLLEN_GUARDIAN, Set.of(SUBMITTED, VERIFIED, APPROVED, RITUAL_READY, ACTIVE),
            ActorRole.CLIMATE_BALANCER, Set.of(ACTIVE),
            ActorRole.MAGIC_ANOMALY_CONTROLLER, Set.of(ACTIVE),
            ActorRole.FAIRY_PARTICIPANT, Set.<SeasonPlanStatus>of(),
            ActorRole.FAIRY_PLANNER, Set.<SeasonPlanStatus>of(),
            ActorRole.CHIEF_GUARDIAN, Set.of(SeasonPlanStatus.values()));
    expected.forEach(
        (role, statuses) -> {
          for (var status : SeasonPlanStatus.values()) {
            if (statuses.contains(status)) {
              allowed(role, status, PLAN);
            } else {
              denied(role, status, PLAN);
            }
          }
        });
  }
}
