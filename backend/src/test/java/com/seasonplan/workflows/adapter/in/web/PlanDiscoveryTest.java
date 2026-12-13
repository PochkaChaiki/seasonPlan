package com.seasonplan.workflows.adapter.in.web;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.seasonplan.identity.api.*;
import com.seasonplan.season.api.*;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.util.*;
import org.junit.jupiter.api.Test;

class PlanDiscoveryTest {
  @Test
  void legacyListUsesUnionOfOwnerAndOperationalVisibility() {
    var actor =
        new CurrentActor(
            UUID.randomUUID(), "user", Set.of(ActorRole.FAIRY_PLANNER, ActorRole.CLIMATE_BALANCER));
    var planning = mock(SeasonPlanning.class);
    var access = mock(PlanReadAccess.class);
    when(access.activeActor()).thenReturn(actor);
    var ownDraft = plan(actor.userId().toString(), SeasonPlanStatus.DRAFT);
    var otherDraft = plan("other", SeasonPlanStatus.DRAFT);
    var active = plan("other", SeasonPlanStatus.ACTIVE);
    var approved = plan("other", SeasonPlanStatus.APPROVED);
    when(planning.listPlans()).thenReturn(List.of(ownDraft, otherDraft, active, approved));
    var controller = new LifecycleController(planning, null, null, null, access, null);
    assertThat(controller.listPlans())
        .extracting(SeasonPlanResponse::id)
        .containsExactly(ownDraft.id(), active.id());
  }

  @Test
  void participantCannotDiscoverPlans() {
    var planning = mock(SeasonPlanning.class);
    var access = mock(PlanReadAccess.class);
    when(access.activeActor())
        .thenReturn(
            new CurrentActor(UUID.randomUUID(), "user", Set.of(ActorRole.FAIRY_PARTICIPANT)));
    var controller = new LifecycleController(planning, null, null, null, access, null);
    assertThatThrownBy(controller::listPlans).isInstanceOf(AccessDeniedForRoleException.class);
    verifyNoInteractions(planning);
  }

  private SeasonFacts plan(String creator, SeasonPlanStatus status) {
    return new SeasonFacts(
        UUID.randomUUID(),
        "spring",
        List.of(),
        List.of(),
        Map.of(),
        Map.of(),
        status,
        null,
        List.of(),
        creator,
        creator,
        java.time.Instant.EPOCH,
        java.time.Instant.EPOCH,
        List.of(),
        null,
        0,
        UUID.randomUUID(),
        null);
  }
}
